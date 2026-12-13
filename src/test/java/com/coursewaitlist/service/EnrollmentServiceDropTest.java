package com.coursewaitlist.service;

import static com.coursewaitlist.domain.InvariantAssertions.assertInvariants;
import static com.coursewaitlist.domain.InvariantAssertions.assertUnchanged;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.coursewaitlist.domain.CourseOffering;
import com.coursewaitlist.domain.DropResult;
import com.coursewaitlist.domain.EnrollResult;
import com.coursewaitlist.domain.InMemoryLearnerDirectory;
import com.coursewaitlist.domain.InMemoryOfferingRepository;
import com.coursewaitlist.domain.Learner;
import com.coursewaitlist.domain.LearnerDirectory;
import com.coursewaitlist.domain.OfferingSnapshot;

/**
 * Fixture: capacity 2, alice and bob seated. The waitlist is built per test from carol, dave and erin,
 * who are all eligible when they join. frank is a known learner who never enrolls.
 */
class EnrollmentServiceDropTest {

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
				new Learner("erin", ALL_PREREQS),
				new Learner("frank", ALL_PREREQS)));
		service = new EnrollmentService(
				new InMemoryOfferingRepository(List.of(offering)),
				learners,
				Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
		assertThat(service.enroll(OFFERING, "alice")).isEqualTo(new EnrollResult.Enrolled());
		assertThat(service.enroll(OFFERING, "bob")).isEqualTo(new EnrollResult.Enrolled());
	}

	@Test
	void drop_enrolledWithWaitlist_promotesHeadAndKeepsRestInOrder() {
		queue("carol", "dave", "erin");
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(OFFERING, "alice");

		assertThat(result).isEqualTo(new DropResult.Dropped(Optional.of("carol"), List.of()));
		assertThat(offering.snapshot().enrolled()).containsExactly("bob", "carol");
		assertThat(offering.snapshot().waitlist()).containsExactly("dave", "erin");
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_enrolledWithEmptyWaitlist_freesSeatWithoutPromotion() {
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(OFFERING, "alice");

		assertThat(result).isEqualTo(new DropResult.Dropped(Optional.empty(), List.of()));
		assertThat(offering.snapshot().enrolled()).containsExactly("bob");
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_headBecameIneligible_skipsAndRemovesHeadThenPromotesNext() {
		queue("carol", "dave", "erin");
		learners.updateCompletedCourses("carol", Set.of("CS101"));
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(OFFERING, "alice");

		assertThat(result).isEqualTo(new DropResult.Dropped(Optional.of("dave"), List.of("carol")));
		assertThat(offering.snapshot().enrolled()).containsExactly("bob", "dave");
		assertThat(offering.snapshot().waitlist()).containsExactly("erin");
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_ineligibleBehindPromotedLearner_staysOnWaitlist() {
		queue("carol", "dave");
		learners.updateCompletedCourses("dave", Set.of());
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(OFFERING, "alice");

		assertThat(result).isEqualTo(new DropResult.Dropped(Optional.of("carol"), List.of()));
		assertThat(offering.snapshot().waitlist()).containsExactly("dave");
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_allWaitlistedIneligible_seatStaysOpenAndWaitlistEmpty() {
		queue("carol", "dave");
		learners.updateCompletedCourses("carol", Set.of());
		learners.updateCompletedCourses("dave", Set.of("MATH101"));
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(OFFERING, "alice");

		assertThat(result).isEqualTo(new DropResult.Dropped(Optional.empty(), List.of("carol", "dave")));
		assertThat(offering.snapshot().enrolled()).containsExactly("bob");
		assertThat(offering.snapshot().waitlist()).isEmpty();
		assertThat(offering.withLock(offering::hasFreeSeat)).isTrue();
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_repeated_secondReturnsNotEnrolledWithoutSecondPromotion() {
		queue("carol", "dave");
		service.drop(OFFERING, "alice");
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(OFFERING, "alice");

		assertThat(result).isEqualTo(new DropResult.NotEnrolled());
		assertThat(offering.snapshot().waitlist()).containsExactly("dave");
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_neverEnrolledLearner_returnsNotEnrolled() {
		queue("carol");
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(OFFERING, "frank");

		assertThat(result).isEqualTo(new DropResult.NotEnrolled());
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_waitlistedLearner_leavesWaitlistKeepingOthersOrderWithoutPromotion() {
		queue("carol", "dave", "erin");
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(OFFERING, "dave");

		assertThat(result).isEqualTo(new DropResult.LeftWaitlist());
		assertThat(offering.snapshot().enrolled()).containsExactly("alice", "bob");
		assertThat(offering.snapshot().waitlist()).containsExactly("carol", "erin");
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_directoryFailsDuringPromotion_leavesStateUnchanged() {
		queue("carol", "dave");
		learners.updateCompletedCourses("carol", Set.of()); // forces the lookup of dave too
		LearnerDirectory failingOnDave = id -> {
			if ("dave".equals(id)) {
				throw new IllegalStateException("directory unavailable");
			}
			return learners.findById(id);
		};
		EnrollmentService failingService = new EnrollmentService(
				new InMemoryOfferingRepository(List.of(offering)), failingOnDave, Clock.systemUTC());
		OfferingSnapshot before = offering.snapshot();

		assertThatThrownBy(() -> failingService.drop(OFFERING, "alice"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("directory unavailable");

		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_skippedLearnerStillIneligible_returnsPrerequisiteNotMet() {
		queue("carol", "dave");
		learners.updateCompletedCourses("carol", Set.of("CS101"));
		service.drop(OFFERING, "alice"); // carol skipped and removed; dave promoted
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "carol");

		assertThat(result).isEqualTo(new EnrollResult.PrerequisiteNotMet(List.of("MATH101")));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_skippedLearnerEligibleAgain_joinsBackOfQueue() {
		queue("carol", "dave", "erin");
		learners.updateCompletedCourses("carol", Set.of());
		service.drop(OFFERING, "alice"); // carol skipped and removed; dave promoted; waitlist [erin]
		learners.updateCompletedCourses("carol", ALL_PREREQS);
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "carol");

		assertThat(result).isEqualTo(new EnrollResult.Waitlisted(2));
		assertThat(offering.snapshot().waitlist()).containsExactly("erin", "carol");
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_afterHeadPromoted_alreadyWaitlistedReportsShiftedPosition() {
		queue("carol", "dave", "erin");
		assertThat(service.enroll(OFFERING, "erin")).isEqualTo(new EnrollResult.AlreadyWaitlisted(3));
		service.drop(OFFERING, "alice"); // carol promoted; waitlist [dave, erin]
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "erin");

		assertThat(result).isEqualTo(new EnrollResult.AlreadyWaitlisted(2));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_afterEarlierLearnerLeaves_alreadyWaitlistedReportsShiftedPosition() {
		queue("carol", "dave", "erin");
		service.drop(OFFERING, "carol"); // LeftWaitlist; waitlist [dave, erin]
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "erin");

		assertThat(result).isEqualTo(new EnrollResult.AlreadyWaitlisted(2));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_afterDropWhenFull_joinsBackOfQueue() {
		queue("carol", "dave");
		service.drop(OFFERING, "alice"); // carol promoted; waitlist [dave]
		OfferingSnapshot before = offering.snapshot();

		EnrollResult result = service.enroll(OFFERING, "alice");

		assertThat(result).isEqualTo(new EnrollResult.Waitlisted(2));
		assertThat(offering.snapshot().waitlist()).containsExactly("dave", "alice");
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "\t" })
	void drop_nullOrBlankLearnerId_returnsInvalidRequest(String learnerId) {
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(OFFERING, learnerId);

		assertThat(result).isInstanceOf(DropResult.InvalidRequest.class);
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   " })
	void drop_nullOrBlankOfferingId_returnsInvalidRequest(String offeringId) {
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(offeringId, "alice");

		assertThat(result).isInstanceOf(DropResult.InvalidRequest.class);
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_unknownLearner_returnsNotFoundLearner() {
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop(OFFERING, "nobody");

		assertThat(result).isEqualTo(new DropResult.NotFound("learner"));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_unknownOffering_returnsNotFoundOffering() {
		OfferingSnapshot before = offering.snapshot();

		DropResult result = service.drop("NOPE999", "alice");

		assertThat(result).isEqualTo(new DropResult.NotFound("offering"));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	/** Waitlists the given learners in order. The offering is already full. */
	private void queue(String... learnerIds) {
		for (String id : learnerIds) {
			assertThat(service.enroll(OFFERING, id)).isInstanceOf(EnrollResult.Waitlisted.class);
		}
	}
}
