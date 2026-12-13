package com.coursewaitlist.domain;

import java.util.List;
import java.util.Objects;

/**
 * Immutable copy of an offering's state, taken under the offering lock.
 * {@code enrolled} is in seating order; {@code waitlist} is learner ids in arrival order.
 */
public record OfferingSnapshot(String offeringId, int capacity, List<String> enrolled, List<String> waitlist) {

	public OfferingSnapshot {
		Objects.requireNonNull(offeringId, "offeringId");
		enrolled = List.copyOf(enrolled);
		waitlist = List.copyOf(waitlist);
	}
}
