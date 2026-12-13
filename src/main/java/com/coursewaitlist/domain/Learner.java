package com.coursewaitlist.domain;

import java.util.Objects;
import java.util.Set;

/**
 * Immutable learner. Eligibility changes by replacing the record in the {@link LearnerDirectory}.
 */
public record Learner(String id, Set<String> completedCourses) {

	public Learner {
		Objects.requireNonNull(id, "id");
		if (id.isBlank()) {
			throw new IllegalArgumentException("learner id must not be blank");
		}
		completedCourses = Set.copyOf(Objects.requireNonNull(completedCourses, "completedCourses"));
	}
}
