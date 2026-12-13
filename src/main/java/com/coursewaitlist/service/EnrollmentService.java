package com.coursewaitlist.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.coursewaitlist.domain.CourseOffering;
import com.coursewaitlist.domain.DropResult;
import com.coursewaitlist.domain.EnrollResult;
import com.coursewaitlist.domain.Learner;
import com.coursewaitlist.domain.LearnerDirectory;
import com.coursewaitlist.domain.OfferingRepository;
import com.coursewaitlist.domain.SnapshotResult;
import com.coursewaitlist.domain.WaitlistEntry;

/**
 * Enroll / drop / waitlist promotion. Plain Java; Spring wires it via config.
 *
 * <p>Every operation on an offering runs entirely inside that offering's fair lock
 * ({@link CourseOffering#withLock}). All checks happen inside the lock, and so does the eligibility
 * read, so check-then-act is never split across threads.
 */
public final class EnrollmentService {

	private final OfferingRepository offerings;
	private final LearnerDirectory learners;
	private final Clock clock;

	public EnrollmentService(OfferingRepository offerings, LearnerDirectory learners, Clock clock) {
		this.offerings = Objects.requireNonNull(offerings, "offerings");
		this.learners = Objects.requireNonNull(learners, "learners");
		this.clock = Objects.requireNonNull(clock, "clock");
	}

	/**
	 * Check order: invalid -> offering not found -> learner not found -> already enrolled ->
	 * already waitlisted -> prerequisite -> capacity. Every result except Enrolled/Waitlisted leaves
	 * state unchanged.
	 */
	public EnrollResult enroll(String offeringId, String learnerId) {
		if (isBlank(offeringId)) {
			return new EnrollResult.InvalidRequest("offeringId must not be blank");
		}
		if (isBlank(learnerId)) {
			return new EnrollResult.InvalidRequest("learnerId must not be blank");
		}
		Optional<CourseOffering> found = offerings.findById(offeringId);
		if (found.isEmpty()) {
			return new EnrollResult.NotFound("offering");
		}
		CourseOffering offering = found.get();
		return offering.withLock(() -> enrollLocked(offering, learnerId));
	}

	private EnrollResult enrollLocked(CourseOffering offering, String learnerId) {
		Optional<Learner> learner = learners.findById(learnerId);
		if (learner.isEmpty()) {
			return new EnrollResult.NotFound("learner");
		}
		if (offering.isEnrolled(learnerId)) {
			return new EnrollResult.AlreadyEnrolled();
		}
		var position = offering.waitlistPosition(learnerId);
		if (position.isPresent()) {
			return new EnrollResult.AlreadyWaitlisted(position.getAsInt());
		}
		List<String> missing = offering.missingPrerequisites(learner.get());
		if (!missing.isEmpty()) {
			return new EnrollResult.PrerequisiteNotMet(missing);
		}
		if (offering.hasFreeSeat()) {
			offering.seat(learnerId);
			return new EnrollResult.Enrolled();
		}
		offering.appendToWaitlist(learnerId, clock.instant());
		return new EnrollResult.Waitlisted(offering.waitlistPosition(learnerId).getAsInt());
	}

	/**
	 * Check order: invalid -> offering not found -> learner not found -> enrolled (Dropped, then
	 * promote) -> waitlisted (LeftWaitlist, no promotion) -> NotEnrolled. Drop and promotion run as one
	 * operation under the offering lock. Only Dropped and LeftWaitlist change state.
	 */
	public DropResult drop(String offeringId, String learnerId) {
		if (isBlank(offeringId)) {
			return new DropResult.InvalidRequest("offeringId must not be blank");
		}
		if (isBlank(learnerId)) {
			return new DropResult.InvalidRequest("learnerId must not be blank");
		}
		Optional<CourseOffering> found = offerings.findById(offeringId);
		if (found.isEmpty()) {
			return new DropResult.NotFound("offering");
		}
		CourseOffering offering = found.get();
		return offering.withLock(() -> dropLocked(offering, learnerId));
	}

	private DropResult dropLocked(CourseOffering offering, String learnerId) {
		if (learners.findById(learnerId).isEmpty()) {
			return new DropResult.NotFound("learner");
		}
		if (offering.isEnrolled(learnerId)) {
			// Plan first: every directory lookup happens here, before any state changes. If a lookup
			// throws, the offering is untouched.
			DropResult.Dropped plan = planPromotion(offering);
			applyDrop(offering, learnerId, plan);
			return plan;
		}
		if (offering.removeFromWaitlist(learnerId)) {
			return new DropResult.LeftWaitlist();
		}
		return new DropResult.NotEnrolled();
	}

	/**
	 * Decides how to fill the seat the drop will free, without changing anything. Walks the waitlist
	 * from the head and re-checks eligibility against the learner directory now, because it can change
	 * while a learner waits. Ineligible entries are skipped (they will be removed: skip-and-remove).
	 * Stops at the first eligible entry, so at most one learner is seated. If none is eligible, every
	 * entry is skipped and the seat stays free.
	 */
	private DropResult.Dropped planPromotion(CourseOffering offering) {
		List<String> skipped = new ArrayList<>();
		for (String candidate : offering.waitlistedLearnerIds()) {
			boolean eligible = learners.findById(candidate)
					.map(learner -> offering.missingPrerequisites(learner).isEmpty())
					.orElse(false); // learners are never deleted; treat a missing record as ineligible
			if (eligible) {
				return new DropResult.Dropped(Optional.of(candidate), skipped);
			}
			skipped.add(candidate);
		}
		return new DropResult.Dropped(Optional.empty(), skipped);
	}

	/**
	 * Applies a plan made under the same lock acquisition. Pure in-memory steps that cannot fail while
	 * the invariants hold: the skipped learners are exactly the head entries, in order, followed by the
	 * promoted learner.
	 */
	private static void applyDrop(CourseOffering offering, String learnerId, DropResult.Dropped plan) {
		offering.unseat(learnerId);
		for (String skippedId : plan.skipped()) {
			removeHead(offering, skippedId);
		}
		plan.promoted().ifPresent(promotedId -> {
			removeHead(offering, promotedId);
			offering.seat(promotedId);
		});
	}

	private static void removeHead(CourseOffering offering, String expectedLearnerId) {
		WaitlistEntry head = offering.pollWaitlistHead().orElseThrow();
		if (!head.learnerId().equals(expectedLearnerId)) {
			throw new IllegalStateException("waitlist head changed under the lock: expected "
					+ expectedLearnerId + ", found " + head.learnerId());
		}
	}

	/**
	 * Consistent copy of the offering's state (taken under its lock). Check order matches enroll/drop:
	 * invalid -> offering not found.
	 */
	public SnapshotResult snapshot(String offeringId) {
		if (isBlank(offeringId)) {
			return new SnapshotResult.InvalidRequest("offeringId must not be blank");
		}
		return offerings.findById(offeringId)
				.<SnapshotResult>map(offering -> new SnapshotResult.Found(offering.snapshot()))
				.orElseGet(() -> new SnapshotResult.NotFound("offering"));
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}
}
