package com.coursewaitlist.domain;

import static com.coursewaitlist.domain.InvariantAssertions.assertInvariants;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CourseOfferingTest {

	@Test
	void constructor_validArguments_createsEmptyOffering() {
		CourseOffering offering = new CourseOffering("CS201", 2, List.of("CS101", "MATH101"));

		OfferingSnapshot snapshot = offering.snapshot();
		assertThat(snapshot).isEqualTo(new OfferingSnapshot("CS201", 2, List.of(), List.of()));
		assertThat(offering.prerequisites()).containsExactly("CS101", "MATH101");
		assertInvariants(snapshot, 2);
	}

	@Test
	void constructor_capacityOne_isAccepted() {
		CourseOffering offering = new CourseOffering("CS201", 1, List.of());

		assertThat(offering.capacity()).isEqualTo(1);
		assertThat(offering.withLock(offering::hasFreeSeat)).isTrue();
		assertInvariants(offering.snapshot(), 1);
	}

	@Test
	void constructor_zeroCapacity_throwsIllegalArgument() {
		assertThatThrownBy(() -> new CourseOffering("CS201", 0, List.of()))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("capacity");
	}

	@Test
	void constructor_negativeCapacity_throwsIllegalArgument() {
		assertThatThrownBy(() -> new CourseOffering("CS201", -1, List.of()))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("capacity");
	}

	@Test
	void constructor_nullId_throwsNullPointer() {
		assertThatThrownBy(() -> new CourseOffering(null, 1, List.of()))
				.isInstanceOf(NullPointerException.class);
	}

	@Test
	void constructor_blankId_throwsIllegalArgument() {
		assertThatThrownBy(() -> new CourseOffering("  ", 1, List.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void constructor_nullPrerequisites_throwsNullPointer() {
		assertThatThrownBy(() -> new CourseOffering("CS201", 1, null))
				.isInstanceOf(NullPointerException.class);
	}

	@Test
	void constructor_nullPrerequisiteElement_throwsNullPointer() {
		assertThatThrownBy(() -> new CourseOffering("CS201", 1, Arrays.asList("CS101", null)))
				.isInstanceOf(NullPointerException.class);
	}

	@Test
	void constructor_duplicatePrerequisite_throwsIllegalArgument() {
		assertThatThrownBy(() -> new CourseOffering("CS201", 1, List.of("CS101", "CS101")))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("duplicate");
	}

	@Test
	void constructor_callerMutatesPrerequisiteList_offeringUnaffected() {
		List<String> prerequisites = new ArrayList<>(List.of("CS101"));
		CourseOffering offering = new CourseOffering("CS201", 1, prerequisites);

		prerequisites.add("MATH101");

		assertThat(offering.prerequisites()).containsExactly("CS101");
		assertInvariants(offering.snapshot(), 1);
	}

	@Test
	void seat_withoutHoldingLock_throwsIllegalState() {
		CourseOffering offering = new CourseOffering("CS201", 1, List.of());

		assertThatThrownBy(() -> offering.seat("alice"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("lock");
		assertInvariants(offering.snapshot(), 1);
		assertThat(offering.snapshot().enrolled()).isEmpty();
	}

	@Test
	void seat_insideWithLock_seatsLearner() {
		CourseOffering offering = new CourseOffering("CS201", 1, List.of());

		offering.withLock(() -> {
			offering.seat("alice");
			return null;
		});

		assertThat(offering.snapshot().enrolled()).containsExactly("alice");
		assertInvariants(offering.snapshot(), 1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "hasFreeSeat", "isEnrolled", "waitlistPosition", "waitlistedLearnerIds" })
	void read_withoutHoldingLock_throwsIllegalState(String read) {
		CourseOffering offering = new CourseOffering("CS201", 1, List.of());
		Runnable call = switch (read) {
			case "hasFreeSeat" -> offering::hasFreeSeat;
			case "isEnrolled" -> () -> offering.isEnrolled("alice");
			case "waitlistPosition" -> () -> offering.waitlistPosition("alice");
			case "waitlistedLearnerIds" -> offering::waitlistedLearnerIds;
			default -> throw new IllegalArgumentException(read);
		};

		assertThatThrownBy(call::run)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("lock");
		assertInvariants(offering.snapshot(), 1);
	}

	@Test
	void snapshot_withoutHoldingLock_isAllowed() {
		CourseOffering offering = new CourseOffering("CS201", 1, List.of());

		assertThat(offering.snapshot()).isEqualTo(new OfferingSnapshot("CS201", 1, List.of(), List.of()));
		assertInvariants(offering.snapshot(), 1);
	}
}
