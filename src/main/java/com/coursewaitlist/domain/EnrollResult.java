package com.coursewaitlist.domain;

import java.util.List;
import java.util.Objects;

/** Outcome of an enroll request. Exhaustive: callers switch over every variant. */
public sealed interface EnrollResult {

	record Enrolled() implements EnrollResult {
	}

	/** @param position 1-based current waitlist position */
	record Waitlisted(int position) implements EnrollResult {
	}

	record AlreadyEnrolled() implements EnrollResult {
	}

	/** @param position 1-based current waitlist position */
	record AlreadyWaitlisted(int position) implements EnrollResult {
	}

	/** @param missing missing prerequisites, in the offering's prerequisite order */
	record PrerequisiteNotMet(List<String> missing) implements EnrollResult {
		public PrerequisiteNotMet {
			missing = List.copyOf(missing);
		}
	}

	record InvalidRequest(String reason) implements EnrollResult {
		public InvalidRequest {
			Objects.requireNonNull(reason, "reason");
		}
	}

	/** @param what "offering" or "learner" */
	record NotFound(String what) implements EnrollResult {
		public NotFound {
			Objects.requireNonNull(what, "what");
		}
	}
}
