package com.coursewaitlist.service;

import static com.coursewaitlist.domain.InvariantAssertions.assertInvariants;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;

import com.coursewaitlist.domain.CourseOffering;
import com.coursewaitlist.domain.DropResult;
import com.coursewaitlist.domain.EnrollResult;
import com.coursewaitlist.domain.InMemoryLearnerDirectory;
import com.coursewaitlist.domain.InMemoryOfferingRepository;
import com.coursewaitlist.domain.Learner;
import com.coursewaitlist.domain.OfferingSnapshot;

/**
 * Races many threads against one offering. All tasks wait on a start gate so they hit the lock at
 * the same moment. A deadlock fails the test rather than hanging it: every wait has a timeout, and
 * each repetition has an overall {@code @Timeout}.
 */
@Timeout(value = 15, unit = TimeUnit.SECONDS)
class EnrollmentConcurrencyTest {

	private static final String OFFERING = "CS201";
	private static final List<String> PREREQS = List.of("CS101", "MATH101");
	private static final long WAIT_SECONDS = 5;

	@RepeatedTest(20)
	void enroll_fiftyDistinctLearnersIntoCapacityTen_exactlyTenEnrolledAndFortyWaitlisted() throws Exception {
		int capacity = 10;
		List<String> ids = ids("L", 50);
		Fixture f = new Fixture(capacity, eligible(ids));

		List<EnrollResult> results = runConcurrently(ids.stream()
				.<Callable<EnrollResult>>map(id -> () -> f.service.enroll(OFFERING, id))
				.toList());

		assertThat(results).filteredOn(EnrollResult.Enrolled.class::isInstance).hasSize(10);
		List<Integer> positions = results.stream()
				.filter(EnrollResult.Waitlisted.class::isInstance)
				.map(r -> ((EnrollResult.Waitlisted) r).position())
				.sorted()
				.toList();
		assertThat(positions).containsExactlyElementsOf(IntStream.rangeClosed(1, 40).boxed().toList());

		// Each reported position is that learner's real place in the queue (nothing left it).
		OfferingSnapshot after = f.offering.snapshot();
		for (int i = 0; i < ids.size(); i++) {
			if (results.get(i) instanceof EnrollResult.Waitlisted(int position)) {
				assertThat(after.waitlist().get(position - 1)).isEqualTo(ids.get(i));
			}
		}
		assertThat(after.enrolled()).hasSize(10);
		assertThat(after.waitlist()).hasSize(40);
		assertInvariants(after, capacity, f.learners);
	}

	@RepeatedTest(20)
	void enroll_sameLearnerTwentyConcurrentRequests_exactlyOneRecord() throws Exception {
		int capacity = 10;
		Fixture f = new Fixture(capacity, eligible(List.of("alice")));

		List<EnrollResult> results = runConcurrently(IntStream.range(0, 20)
				.<Callable<EnrollResult>>mapToObj(i -> () -> f.service.enroll(OFFERING, "alice"))
				.toList());

		assertThat(results).filteredOn(EnrollResult.Enrolled.class::isInstance).hasSize(1);
		assertThat(results).filteredOn(EnrollResult.AlreadyEnrolled.class::isInstance).hasSize(19);
		OfferingSnapshot after = f.offering.snapshot();
		assertThat(after.enrolled()).containsExactly("alice");
		assertThat(after.waitlist()).isEmpty();
		assertInvariants(after, capacity, f.learners);
	}

	/**
	 * Setup: 10 seated (E), 20 waiting (W00..W19), of which W01, W05, W09, W13, W17 became ineligible
	 * while waiting. So 15 eligible learners are waiting, more than the 10 drops. Then, all at once:
	 * every E is dropped twice, 10 new eligible learners (N) enroll, and 5 ineligible learners (X) try
	 * to enroll.
	 *
	 * <p>Because eligible learners always outnumber drops, every successful drop must promote one
	 * learner. FIFO plus skip-and-remove then pins exactly who is promoted and who is skipped, whatever
	 * order the threads ran in.
	 */
	@RepeatedTest(20)
	void dropAndEnroll_interleavedConcurrently_everySuccessfulDropPromotesInFifoOrder() throws Exception {
		int capacity = 10;
		List<String> seated = ids("E", 10);
		List<String> waiting = ids("W", 20);
		List<String> newcomers = ids("N", 10);
		List<String> ineligibleNewcomers = ids("X", 5);
		Set<String> becameIneligible = Set.of("W01", "W05", "W09", "W13", "W17");

		List<Learner> all = new ArrayList<>();
		all.addAll(eligible(seated));
		all.addAll(eligible(waiting));
		all.addAll(eligible(newcomers));
		ineligibleNewcomers.forEach(id -> all.add(new Learner(id, Set.of())));
		Fixture f = new Fixture(capacity, all);
		seated.forEach(id -> assertThat(f.service.enroll(OFFERING, id)).isEqualTo(new EnrollResult.Enrolled()));
		waiting.forEach(id -> assertThat(f.service.enroll(OFFERING, id)).isInstanceOf(EnrollResult.Waitlisted.class));
		becameIneligible.forEach(id -> f.learners.updateCompletedCourses(id, Set.of()));

		List<Callable<Object>> tasks = new ArrayList<>();
		for (String id : seated) {
			tasks.add(() -> f.service.drop(OFFERING, id));
			tasks.add(() -> f.service.drop(OFFERING, id)); // concurrent duplicate drop
		}
		newcomers.forEach(id -> tasks.add(() -> f.service.enroll(OFFERING, id)));
		ineligibleNewcomers.forEach(id -> tasks.add(() -> f.service.enroll(OFFERING, id)));
		List<Object> results = runConcurrently(tasks);

		List<DropResult.Dropped> drops = results.stream()
				.filter(DropResult.Dropped.class::isInstance).map(DropResult.Dropped.class::cast).toList();
		List<String> promoted = drops.stream().map(DropResult.Dropped::promoted).flatMap(Optional::stream).toList();
		List<String> skipped = drops.stream().flatMap(d -> d.skipped().stream()).toList();

		// Each seated learner: exactly one successful drop, and the duplicate gets NotEnrolled.
		assertThat(drops).hasSize(10);
		assertThat(results).filteredOn(DropResult.NotEnrolled.class::isInstance).hasSize(10);

		// Promotions == successful drops, because eligible learners were always waiting.
		assertThat(promoted).hasSize(drops.size()).doesNotHaveDuplicates();

		// FIFO + skip-and-remove: the first 10 eligible waiters are promoted; only the ineligible ones
		// ahead of the 10th are skipped, each exactly once.
		List<String> eligibleWaiting = waiting.stream().filter(id -> !becameIneligible.contains(id)).toList();
		assertThat(promoted).containsExactlyInAnyOrderElementsOf(eligibleWaiting.subList(0, 10));
		assertThat(skipped).containsExactlyInAnyOrder("W01", "W05", "W09");

		// Seats were never free, so every newcomer waits; ineligible ones are rejected.
		assertThat(results).filteredOn(EnrollResult.Waitlisted.class::isInstance).hasSize(newcomers.size());
		assertThat(results).filteredOn(EnrollResult.PrerequisiteNotMet.class::isInstance)
				.hasSize(ineligibleNewcomers.size());

		// Final state: promoted fill all seats; the rest of the queue is in order, newcomers at the back.
		OfferingSnapshot after = f.offering.snapshot();
		assertThat(after.enrolled()).containsExactlyInAnyOrderElementsOf(promoted);
		List<String> remainingWaiters = waiting.subList(waiting.indexOf("W13"), waiting.size());
		assertThat(after.waitlist().subList(0, remainingWaiters.size())).containsExactlyElementsOf(remainingWaiters);
		assertThat(after.waitlist().subList(remainingWaiters.size(), after.waitlist().size()))
				.containsExactlyInAnyOrderElementsOf(newcomers);
		assertInvariants(after, capacity, f.learners);
	}

	// ---- helpers ----

	/**
	 * Runs every task on its own thread, released together by a start gate. Returns results in task
	 * order. A thread that cannot start, or a task that cannot finish, within the timeout fails the test.
	 */
	private static <T> List<T> runConcurrently(List<? extends Callable<? extends T>> tasks) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
		CountDownLatch ready = new CountDownLatch(tasks.size());
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<? extends T>> futures = new ArrayList<>();
			for (Callable<? extends T> task : tasks) {
				futures.add(pool.submit(() -> {
					ready.countDown();
					if (!start.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
						throw new IllegalStateException("start gate never opened");
					}
					return task.call();
				}));
			}
			assertThat(ready.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("all threads ready").isTrue();
			start.countDown();
			List<T> results = new ArrayList<>();
			for (Future<? extends T> future : futures) {
				results.add(future.get(WAIT_SECONDS, TimeUnit.SECONDS)); // TimeoutException => likely deadlock
			}
			return results;
		} finally {
			pool.shutdownNow();
			assertThat(pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS)).as("pool terminated").isTrue();
		}
	}

	private static List<String> ids(String prefix, int count) {
		return IntStream.range(0, count).mapToObj(i -> String.format("%s%02d", prefix, i)).toList();
	}

	private static List<Learner> eligible(List<String> ids) {
		return ids.stream().map(id -> new Learner(id, Set.copyOf(PREREQS))).toList();
	}

	private static final class Fixture {
		final CourseOffering offering;
		final InMemoryLearnerDirectory learners;
		final EnrollmentService service;

		Fixture(int capacity, List<Learner> seed) {
			offering = new CourseOffering(OFFERING, capacity, PREREQS);
			learners = new InMemoryLearnerDirectory(seed);
			service = new EnrollmentService(new InMemoryOfferingRepository(List.of(offering)), learners,
					Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
		}
	}
}
