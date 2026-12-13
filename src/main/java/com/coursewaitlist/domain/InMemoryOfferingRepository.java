package com.coursewaitlist.domain;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Seeded offering store. The map itself is thread-safe; the offerings it returns are not, and must be
 * accessed under their lock.
 */
public final class InMemoryOfferingRepository implements OfferingRepository {

	private final Map<String, CourseOffering> offerings = new ConcurrentHashMap<>();

	public InMemoryOfferingRepository(Collection<CourseOffering> seed) {
		for (CourseOffering offering : seed) {
			if (offerings.putIfAbsent(offering.id(), offering) != null) {
				throw new IllegalArgumentException("duplicate offering id: " + offering.id());
			}
		}
	}

	@Override
	public Optional<CourseOffering> findById(String offeringId) {
		return offeringId == null ? Optional.empty() : Optional.ofNullable(offerings.get(offeringId));
	}
}
