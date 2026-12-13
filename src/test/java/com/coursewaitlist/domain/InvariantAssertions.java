package com.coursewaitlist.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

/**
 * Invariant checks shared by all tests (see CLAUDE.md). Call {@code assertInvariants} at the end of
 * every test. On rejected paths, also call {@code assertUnchanged(before, after)} (I6).
 * The checks that need a before/after comparison (I4, I5) arrive with drop/promotion.
 */
public final class InvariantAssertions {

	private InvariantAssertions() {
	}

	/** I1–I3, plus: capacity is the expected fixed value. */
	public static void assertInvariants(OfferingSnapshot s, int expectedCapacity) {
		assertThat(s.capacity())
				.as("capacity is fixed")
				.isEqualTo(expectedCapacity);

		// I1 enrolled <= capacity
		assertThat(s.enrolled().size())
				.as("I1 enrolled <= capacity")
				.isLessThanOrEqualTo(s.capacity());

		// I2 learner at most once across enrolled ∪ waitlist
		List<String> all = new ArrayList<>(s.enrolled());
		all.addAll(s.waitlist());
		assertThat(all)
				.as("I2 learner at most once across enrolled and waitlist")
				.doesNotHaveDuplicates();

		// I3 waitlist non-empty => enrolled == capacity
		if (!s.waitlist().isEmpty()) {
			assertThat(s.enrolled())
					.as("I3 waitlist non-empty implies offering is full")
					.hasSize(s.capacity());
		}
	}

	/**
	 * Same as {@link #assertInvariants(OfferingSnapshot, int)}, plus a state check relevant to I6:
	 * every id in enrolled or the waitlist is a known learner, so a rejected unknown or blank id
	 * never got into state.
	 */
	public static void assertInvariants(OfferingSnapshot s, int expectedCapacity, LearnerDirectory learners) {
		assertInvariants(s, expectedCapacity);
		List<String> all = new ArrayList<>(s.enrolled());
		all.addAll(s.waitlist());
		assertThat(all)
				.as("only known learners are in state")
				.allSatisfy(id -> assertThat(learners.findById(id)).isPresent());
	}

	/** I6: a rejected operation leaves the offering's state exactly as it was. */
	public static void assertUnchanged(OfferingSnapshot before, OfferingSnapshot after) {
		assertThat(after)
				.as("I6 rejected operation must not change state")
				.isEqualTo(before);
	}
}
