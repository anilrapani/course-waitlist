package com.coursewaitlist.domain;

import java.util.Optional;

/**
 * Read access to learners. Eligibility is always read through here (never cached), because a
 * learner's completed courses can change while they wait.
 */
public interface LearnerDirectory {

	Optional<Learner> findById(String learnerId);
}
