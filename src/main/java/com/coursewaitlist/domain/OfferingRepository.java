package com.coursewaitlist.domain;

import java.util.Optional;

/** Lookup of offerings. Offerings are seeded; creating or deleting them is out of scope. */
public interface OfferingRepository {

	Optional<CourseOffering> findById(String offeringId);
}
