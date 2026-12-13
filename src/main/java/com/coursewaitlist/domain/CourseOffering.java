package com.coursewaitlist.domain;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Aggregate for one course offering: seats and FIFO waitlist.
 *
 * <p>Not thread-safe. Every read and mutation must happen while holding the offering's lock
 * (owned by the service). Public accessors return read-only views; state changes only through the
 * package-private mutators, which also guard the structural invariants (I1, I2) and throw
 * {@link IllegalStateException} if a caller breaks them. Policy decisions (eligibility, promotion,
 * result types) belong to the service, not here.
 */
public final class CourseOffering {

	private final String id;
	private final int capacity;
	private final List<String> prerequisites;
	private final LinkedHashSet<String> enrolled = new LinkedHashSet<>();
	private final ArrayDeque<WaitlistEntry> waitlist = new ArrayDeque<>();
	private long nextSequence = 1;

	public CourseOffering(String id, int capacity, List<String> prerequisites) {
		Objects.requireNonNull(id, "id");
		if (id.isBlank()) {
			throw new IllegalArgumentException("offering id must not be blank");
		}
		if (capacity <= 0) {
			throw new IllegalArgumentException("capacity must be positive, was " + capacity);
		}
		Objects.requireNonNull(prerequisites, "prerequisites");
		List<String> copy = List.copyOf(prerequisites); // rejects null elements
		if (new HashSet<>(copy).size() != copy.size()) {
			throw new IllegalArgumentException("duplicate prerequisite in " + copy);
		}
		this.id = id;
		this.capacity = capacity;
		this.prerequisites = copy;
	}

	// ---- read-only views ----

	public String id() {
		return id;
	}

	public int capacity() {
		return capacity;
	}

	/** Prerequisites in declared order (the order used for {@code PrerequisiteNotMet.missing}). */
	public List<String> prerequisites() {
		return prerequisites;
	}

	/** Live read-only view, in seating order. */
	public Set<String> enrolled() {
		return Collections.unmodifiableSet(enrolled);
	}

	/** Live read-only view, head first (arrival order). */
	public Collection<WaitlistEntry> waitlist() {
		return Collections.unmodifiableCollection(waitlist);
	}

	public boolean isEnrolled(String learnerId) {
		return enrolled.contains(learnerId);
	}

	public boolean isWaitlisted(String learnerId) {
		return waitlistPosition(learnerId).isPresent();
	}

	/** 1-based current position, or empty if the learner is not waitlisted. */
	public OptionalInt waitlistPosition(String learnerId) {
		int position = 1;
		for (WaitlistEntry entry : waitlist) {
			if (entry.learnerId().equals(learnerId)) {
				return OptionalInt.of(position);
			}
			position++;
		}
		return OptionalInt.empty();
	}

	public boolean hasFreeSeat() {
		return enrolled.size() < capacity;
	}

	public OfferingSnapshot snapshot() {
		return new OfferingSnapshot(id, capacity, List.copyOf(enrolled),
				waitlist.stream().map(WaitlistEntry::learnerId).toList());
	}

	// ---- mutators: package-private, called by the service under the offering lock ----

	void seat(String learnerId) {
		requireAbsent(learnerId);
		if (!hasFreeSeat()) {
			throw new IllegalStateException("no free seat in " + id);
		}
		enrolled.add(learnerId);
	}

	boolean unseat(String learnerId) {
		return enrolled.remove(learnerId);
	}

	WaitlistEntry appendToWaitlist(String learnerId, Instant joinedAt) {
		requireAbsent(learnerId);
		WaitlistEntry entry = new WaitlistEntry(learnerId, nextSequence++, joinedAt);
		waitlist.addLast(entry);
		return entry;
	}

	boolean removeFromWaitlist(String learnerId) {
		for (Iterator<WaitlistEntry> it = waitlist.iterator(); it.hasNext();) {
			if (it.next().learnerId().equals(learnerId)) {
				it.remove();
				return true;
			}
		}
		return false;
	}

	Optional<WaitlistEntry> pollWaitlistHead() {
		return Optional.ofNullable(waitlist.pollFirst());
	}

	private void requireAbsent(String learnerId) {
		Objects.requireNonNull(learnerId, "learnerId");
		if (isEnrolled(learnerId) || isWaitlisted(learnerId)) {
			throw new IllegalStateException(learnerId + " already holds a seat or waitlist entry in " + id);
		}
	}
}
