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
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Aggregate for one course offering: seats and FIFO waitlist.
 *
 * <p>Concurrency: each offering owns one fair {@link ReentrantLock}. A whole operation (all checks
 * plus the state change) runs inside {@link #withLock}. Mutators throw {@link IllegalStateException}
 * unless the calling thread holds this lock, so check-then-act outside the lock is impossible.
 * They also guard the structural invariants I1 (capacity) and I2 (no duplicates).
 * {@link #snapshot()} takes the lock itself. Other accessors read live state and must be called
 * inside {@code withLock}.
 *
 * <p>Policy (check order, eligibility at promotion, result types) belongs to the service, not here.
 */
public final class CourseOffering {

	private final String id;
	private final int capacity;
	private final List<String> prerequisites;
	private final LinkedHashSet<String> enrolled = new LinkedHashSet<>();
	private final ArrayDeque<WaitlistEntry> waitlist = new ArrayDeque<>();
	private final ReentrantLock lock = new ReentrantLock(true);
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

	/**
	 * Prerequisites the learner has not completed, in declared order. Empty means eligible (the rule:
	 * completedCourses contains ALL prerequisites). Prerequisites are immutable, so this needs no lock.
	 */
	public List<String> missingPrerequisites(Learner learner) {
		return prerequisites.stream()
				.filter(course -> !learner.completedCourses().contains(course))
				.toList();
	}

	/** Consistent copy of the current state, taken under the offering lock. */
	public OfferingSnapshot snapshot() {
		return withLock(() -> new OfferingSnapshot(id, capacity, List.copyOf(enrolled),
				waitlist.stream().map(WaitlistEntry::learnerId).toList()));
	}

	// ---- locking ----

	/** Runs {@code action} while holding this offering's fair lock. Reentrant. */
	public <T> T withLock(Supplier<T> action) {
		lock.lock();
		try {
			return action.get();
		} finally {
			lock.unlock();
		}
	}

	// ---- mutators: callable only while holding this offering's lock ----

	public void seat(String learnerId) {
		requireLockHeld();
		requireAbsent(learnerId);
		if (!hasFreeSeat()) {
			throw new IllegalStateException("no free seat in " + id);
		}
		enrolled.add(learnerId);
	}

	public boolean unseat(String learnerId) {
		requireLockHeld();
		return enrolled.remove(learnerId);
	}

	public WaitlistEntry appendToWaitlist(String learnerId, Instant joinedAt) {
		requireLockHeld();
		requireAbsent(learnerId);
		WaitlistEntry entry = new WaitlistEntry(learnerId, nextSequence++, joinedAt);
		waitlist.addLast(entry);
		return entry;
	}

	public boolean removeFromWaitlist(String learnerId) {
		requireLockHeld();
		for (Iterator<WaitlistEntry> it = waitlist.iterator(); it.hasNext();) {
			if (it.next().learnerId().equals(learnerId)) {
				it.remove();
				return true;
			}
		}
		return false;
	}

	public Optional<WaitlistEntry> pollWaitlistHead() {
		requireLockHeld();
		return Optional.ofNullable(waitlist.pollFirst());
	}

	private void requireLockHeld() {
		if (!lock.isHeldByCurrentThread()) {
			throw new IllegalStateException("offering " + id + " mutated without holding its lock");
		}
	}

	private void requireAbsent(String learnerId) {
		Objects.requireNonNull(learnerId, "learnerId");
		if (isEnrolled(learnerId) || isWaitlisted(learnerId)) {
			throw new IllegalStateException(learnerId + " already holds a seat or waitlist entry in " + id);
		}
	}
}
