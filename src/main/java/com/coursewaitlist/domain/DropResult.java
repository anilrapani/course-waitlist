package com.coursewaitlist.domain;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Outcome of a drop request. Exhaustive: callers switch over every variant. */
public sealed interface DropResult {

	/**
	 * An enrolled learner dropped.
	 *
	 * @param promoted the learner seated from the waitlist, if any
	 * @param skipped  ineligible learners removed from the waitlist head, in waitlist order
	 */
	record Dropped(Optional<String> promoted, List<String> skipped) implements DropResult {
		public Dropped {
			Objects.requireNonNull(promoted, "promoted");
			skipped = List.copyOf(skipped);
		}
	}

	record LeftWaitlist() implements DropResult {
	}

	record NotEnrolled() implements DropResult {
	}

	record InvalidRequest(String reason) implements DropResult {
		public InvalidRequest {
			Objects.requireNonNull(reason, "reason");
		}
	}

	/** @param what "offering" or "learner" */
	record NotFound(String what) implements DropResult {
		public NotFound {
			Objects.requireNonNull(what, "what");
		}
	}
}
