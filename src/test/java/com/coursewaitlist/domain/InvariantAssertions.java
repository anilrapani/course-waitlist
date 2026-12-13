package com.coursewaitlist.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

/**
 * Invariant checks shared by all tests (see CLAUDE.md). State invariants I1–I3 only for now;
 * transition invariants I4–I6 ({@code assertTransition}) arrive with the service.
 */
public final class InvariantAssertions {

	private InvariantAssertions() {
	}

	public static void assertStateInvariants(OfferingSnapshot s) {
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
}
