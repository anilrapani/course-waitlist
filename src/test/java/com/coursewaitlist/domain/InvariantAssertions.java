package com.coursewaitlist.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

/**
 * Invariant checks shared by all tests (see CLAUDE.md). Call {@code assertInvariants} at the end of
 * every test: the before/after overload when an operation ran (adds I4, I5). On rejected paths, also
 * call {@code assertUnchanged(before, after)} (I6).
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

	/**
	 * Full check for one operation: everything in
	 * {@link #assertInvariants(OfferingSnapshot, int, LearnerDirectory)} on {@code after}, plus the
	 * transition invariants between {@code before} and {@code after}:
	 * <ul>
	 * <li>I4: learners who were already waiting keep their relative order; new waitlist entries join at
	 * the back; at most one learner is newly seated; a learner promoted from the waitlist was the
	 * earliest eligible entry, so every entry ahead of them is gone from state and ineligible now.</li>
	 * <li>I5: every newly seated learner is eligible per the learner directory now. Tests change
	 * eligibility only before the operation, so "now" equals "when seated".</li>
	 * </ul>
	 */
	public static void assertInvariants(OfferingSnapshot before, OfferingSnapshot after,
			CourseOffering offering, LearnerDirectory learners) {
		assertInvariants(after, offering.capacity(), learners);

		// I4a: the learners waiting both before and after keep their relative order, and new entries are at the back
		List<String> stillWaiting = before.waitlist().stream().filter(after.waitlist()::contains).toList();
		List<String> joined = after.waitlist().stream().filter(id -> !before.waitlist().contains(id)).toList();
		List<String> expectedWaitlist = new ArrayList<>(stillWaiting);
		expectedWaitlist.addAll(joined);
		assertThat(after.waitlist())
				.as("I4 waitlist keeps arrival order; new entries join at the back")
				.containsExactlyElementsOf(expectedWaitlist);

		// I4b: at most one learner newly seated per operation
		List<String> newlySeated = after.enrolled().stream().filter(id -> !before.enrolled().contains(id)).toList();
		assertThat(newlySeated)
				.as("I4 at most one learner seated per operation")
				.hasSizeLessThanOrEqualTo(1);

		// I4c: a promoted learner was the earliest eligible waitlist entry
		for (String promoted : newlySeated) {
			int index = before.waitlist().indexOf(promoted);
			for (String ahead : before.waitlist().subList(0, Math.max(index, 0))) {
				assertThat(after.waitlist().contains(ahead) || after.enrolled().contains(ahead))
						.as("I4 entry %s ahead of promoted %s must have been skipped and removed", ahead, promoted)
						.isFalse();
				assertThat(isEligible(ahead, offering, learners))
						.as("I4 entry %s ahead of promoted %s must be ineligible", ahead, promoted)
						.isFalse();
			}
		}

		// I5: every newly seated learner is eligible
		assertThat(newlySeated)
				.as("I5 every newly seated learner is eligible")
				.allSatisfy(id -> assertThat(isEligible(id, offering, learners)).isTrue());
	}

	private static boolean isEligible(String learnerId, CourseOffering offering, LearnerDirectory learners) {
		return learners.findById(learnerId)
				.map(learner -> offering.missingPrerequisites(learner).isEmpty())
				.orElse(false);
	}

	/** I6: a rejected operation leaves the offering's state exactly as it was. */
	public static void assertUnchanged(OfferingSnapshot before, OfferingSnapshot after) {
		assertThat(after)
				.as("I6 rejected operation must not change state")
				.isEqualTo(before);
	}
}
