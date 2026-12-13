package com.coursewaitlist.domain;

import java.util.Collection;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Seeded, thread-safe learner store. Records are immutable; an update swaps the whole record, so a
 * concurrent reader sees either the old or the new record, never a partial one.
 */
public final class InMemoryLearnerDirectory implements LearnerDirectory {

	private final ConcurrentHashMap<String, Learner> learners = new ConcurrentHashMap<>();

	public InMemoryLearnerDirectory(Collection<Learner> seed) {
		for (Learner learner : seed) {
			if (learners.putIfAbsent(learner.id(), learner) != null) {
				throw new IllegalArgumentException("duplicate learner id: " + learner.id());
			}
		}
	}

	@Override
	public Optional<Learner> findById(String learnerId) {
		return learnerId == null ? Optional.empty() : Optional.ofNullable(learners.get(learnerId));
	}

	/**
	 * Replaces a learner's completed courses. Test seam: learner management is out of scope, but
	 * eligibility must be able to change while a learner waits.
	 *
	 * @throws NoSuchElementException if the learner does not exist
	 */
	public Learner updateCompletedCourses(String learnerId, Set<String> completedCourses) {
		Learner updated = learners.computeIfPresent(learnerId,
				(id, old) -> new Learner(id, completedCourses));
		if (updated == null) {
			throw new NoSuchElementException("unknown learner: " + learnerId);
		}
		return updated;
	}
}
