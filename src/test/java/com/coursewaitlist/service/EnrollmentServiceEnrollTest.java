package com.coursewaitlist.service;

import static com.coursewaitlist.domain.InvariantAssertions.assertInvariants;
import static com.coursewaitlist.domain.InvariantAssertions.assertUnchanged;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.coursewaitlist.domain.CourseOffering;
import com.coursewaitlist.domain.EnrollResult;
import com.coursewaitlist.domain.InMemoryLearnerDirectory;
import com.coursewaitlist.domain.InMemoryOfferingRepository;
import com.coursewaitlist.domain.Learner;
import com.coursewaitlist.domain.OfferingSnapshot;

class EnrollmentServiceEnrollTest {

	private static final String OFFERING = "CS201";
	private static final int CAPACITY = 2;
	private static final Set<String> ALL_PREREQS = Set.of("CS101", "MATH101");

	private CourseOffering offering;
	private InMemoryLearnerDirectory learners;
	private EnrollmentService service;

	@BeforeEach
	void setUp() {
		offering = new CourseOffering(OFFERING, CAPACITY, List.of("CS101", "MATH101"));
		learners = new InMemoryLearnerDirectory(List.of(
				new Learner("alice", ALL_PREREQS),
				new Learner("bob", ALL_PREREQS),
				new Learner("carol", ALL_PREREQS),
				new Learner("dave", ALL_PREREQS),
				new Learner("erin", Set.of("CS101")),
				new Learner("frank", Set.of())));
		service = new EnrollmentService(
				new InMemoryOfferingRepository(List.of(offering)),
				learners,
				Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
	}

	@Test
	void enroll_seatAvailable_returnsEnrolled() {
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "alice");

		assertThat(result).isEqualTo(new EnrollResult.Enrolled());
		assertThat(offering.snapshot().enrolled()).containsExactly("alice");
		assertThat(offering.snapshot().waitlist()).isEmpty();
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_offeringFull_returnsWaitlistedWithPositionInArrivalOrder() {
		fill();
		OfferingSnapshot before = offering.snapshot();

		EnrollResult first = service.enroll(OFFERING, "carol");
		EnrollResult second = service.enroll(OFFERING, "dave");

		assertThat(first).isEqualTo(new EnrollResult.Waitlisted(1));
		assertThat(second).isEqualTo(new EnrollResult.Waitlisted(2));
		assertThat(offering.snapshot().enrolled()).containsExactly("alice", "bob");
		assertThat(offering.snapshot().waitlist()).containsExactly("carol", "dave");
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_alreadyEnrolled_returnsAlreadyEnrolledWithoutStateChange() {
		service.enroll(OFFERING, "alice");
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "alice");

		assertThat(result).isEqualTo(new EnrollResult.AlreadyEnrolled());
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_alreadyWaitlisted_returnsSamePositionWithoutStateChange() {
		fill();
		service.enroll(OFFERING, "carol");
		service.enroll(OFFERING, "dave");
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "dave");

		assertThat(result).isEqualTo(new EnrollResult.AlreadyWaitlisted(2));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_noPrerequisitesCompleted_returnsPrerequisiteNotMetListingAllInOfferingOrder() {
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "frank");

		assertThat(result).isEqualTo(new EnrollResult.PrerequisiteNotMet(List.of("CS101", "MATH101")));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_prerequisiteMissingWhileFull_returnsPrerequisiteNotMetAndIsNotWaitlisted() {
		fill();
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "erin");

		assertThat(result).isEqualTo(new EnrollResult.PrerequisiteNotMet(List.of("MATH101")));
		assertThat(offering.snapshot().waitlist()).doesNotContain("erin");
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "\t" })
	void enroll_nullOrBlankLearnerId_returnsInvalidRequest(String learnerId) {
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, learnerId);

		assertThat(result).isInstanceOf(EnrollResult.InvalidRequest.class);
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   " })
	void enroll_nullOrBlankOfferingId_returnsInvalidRequest(String offeringId) {
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(offeringId, "alice");

		assertThat(result).isInstanceOf(EnrollResult.InvalidRequest.class);
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_unknownLearner_returnsNotFoundLearner() {
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "nobody");

		assertThat(result).isEqualTo(new EnrollResult.NotFound("learner"));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_unknownOffering_returnsNotFoundOffering() {
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll("NOPE999", "alice");

		assertThat(result).isEqualTo(new EnrollResult.NotFound("offering"));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_unknownOfferingAndBlankLearner_returnsInvalidRequestFirst() {
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll("NOPE999", " ");

		assertThat(result).isInstanceOf(EnrollResult.InvalidRequest.class);
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_unknownOfferingAndUnknownLearner_returnsNotFoundOfferingFirst() {
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll("NOPE999", "nobody");

		assertThat(result).isEqualTo(new EnrollResult.NotFound("offering"));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_alreadyEnrolledButNowIneligible_returnsAlreadyEnrolledBeforePrerequisiteCheck() {
		service.enroll(OFFERING, "alice");
		learners.updateCompletedCourses("alice", Set.of());
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "alice");

		assertThat(result).isEqualTo(new EnrollResult.AlreadyEnrolled());
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	/** Seats alice and bob, filling the offering. */
	private void fill() {
		assertThat(service.enroll(OFFERING, "alice")).isEqualTo(new EnrollResult.Enrolled());
		assertThat(service.enroll(OFFERING, "bob")).isEqualTo(new EnrollResult.Enrolled());
	}
}
