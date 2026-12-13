package com.coursewaitlist.service;

import static com.coursewaitlist.domain.InvariantAssertions.assertInvariants;
import static com.coursewaitlist.domain.InvariantAssertions.assertUnchanged;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.coursewaitlist.domain.CourseOffering;
import com.coursewaitlist.domain.InMemoryLearnerDirectory;
import com.coursewaitlist.domain.InMemoryOfferingRepository;
import com.coursewaitlist.domain.Learner;
import com.coursewaitlist.domain.OfferingSnapshot;
import com.coursewaitlist.domain.SnapshotResult;

class EnrollmentServiceSnapshotTest {

	private static final String OFFERING = "CS201";

	private CourseOffering offering;
	private InMemoryLearnerDirectory learners;
	private EnrollmentService service;

	@BeforeEach
	void setUp() {
		offering = new CourseOffering(OFFERING, 1, List.of("CS101"));
		learners = new InMemoryLearnerDirectory(List.of(
				new Learner("alice", Set.of("CS101")),
				new Learner("bob", Set.of("CS101"))));
		service = new EnrollmentService(new InMemoryOfferingRepository(List.of(offering)), learners,
				Clock.systemUTC());
		service.enroll(OFFERING, "alice");
		service.enroll(OFFERING, "bob");
	}

	@Test
	void snapshot_knownOffering_returnsFoundWithCurrentState() {
		OfferingSnapshot before = offering.snapshot();

		SnapshotResult result = service.snapshot(OFFERING);

		assertThat(result).isEqualTo(new SnapshotResult.Found(
				new OfferingSnapshot(OFFERING, 1, List.of("alice"), List.of("bob"))));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   " })
	void snapshot_nullOrBlankOfferingId_returnsInvalidRequest(String offeringId) {
		OfferingSnapshot before = offering.snapshot();

		SnapshotResult result = service.snapshot(offeringId);

		assertThat(result).isInstanceOf(SnapshotResult.InvalidRequest.class);
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void snapshot_unknownOffering_returnsNotFoundOffering() {
		OfferingSnapshot before = offering.snapshot();

		SnapshotResult result = service.snapshot("NOPE999");

		assertThat(result).isEqualTo(new SnapshotResult.NotFound("offering"));
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}
}
