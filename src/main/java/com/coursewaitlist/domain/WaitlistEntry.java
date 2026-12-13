package com.coursewaitlist.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * A learner's place in the waitlist. {@code sequence} is assigned by the offering and is strictly
 * increasing, so FIFO order never depends on clock resolution; {@code joinedAt} is informational.
 */
public record WaitlistEntry(String learnerId, long sequence, Instant joinedAt) {

	public WaitlistEntry {
		Objects.requireNonNull(learnerId, "learnerId");
		Objects.requireNonNull(joinedAt, "joinedAt");
	}
}
