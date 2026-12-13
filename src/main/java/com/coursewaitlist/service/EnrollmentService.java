package com.coursewaitlist.service;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.coursewaitlist.domain.CourseOffering;
import com.coursewaitlist.domain.EnrollResult;
import com.coursewaitlist.domain.Learner;
import com.coursewaitlist.domain.LearnerDirectory;
import com.coursewaitlist.domain.OfferingRepository;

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

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}
}
