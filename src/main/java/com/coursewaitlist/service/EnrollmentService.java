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
import com.coursewaitlist.domain.OfferingSnapshot;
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
		if (offering.unseat(learnerId)) {
			return promote(offering);
		}
		if (offering.removeFromWaitlist(learnerId)) {
			return new DropResult.LeftWaitlist();
		}
		return new DropResult.NotEnrolled();
	}

	/**
	 * Fills the one seat a drop freed. Works from the waitlist head and re-checks eligibility against
	 * the learner directory now, because it can change while a learner waits. Ineligible entries are
	 * removed and reported (skip-and-remove). Stops at the first eligible entry, so at most one learner
	 * is seated. If no entry is eligible, the waitlist ends empty and the seat stays free.
	 */
	private DropResult.Dropped promote(CourseOffering offering) {
		List<String> skipped = new ArrayList<>();
		Optional<WaitlistEntry> head;
		while ((head = offering.pollWaitlistHead()).isPresent()) {
			String candidate = head.get().learnerId();
			boolean eligible = learners.findById(candidate)
					.map(learner -> offering.missingPrerequisites(learner).isEmpty())
					.orElse(false); // learners are never deleted; treat a missing record as ineligible
			if (eligible) {
				offering.seat(candidate);
				return new DropResult.Dropped(Optional.of(candidate), skipped);
			}
			skipped.add(candidate);
		}
		return new DropResult.Dropped(Optional.empty(), skipped);
	}

	/** Consistent copy of the offering's state (taken under its lock), or empty if the id is unknown. */
	public Optional<OfferingSnapshot> snapshot(String offeringId) {
		if (isBlank(offeringId)) {
			return Optional.empty();
		}
		return offerings.findById(offeringId).map(CourseOffering::snapshot);
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}
}
