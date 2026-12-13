```markdown
# course-waitlist

Bounded assessment: enroll / drop / FIFO waitlist promotion for ONE course offering.
Java 21, Spring Boot (web only), JUnit 5 + AssertJ, Maven wrapper, in-memory storage.

## Scope (do not exceed)
- No frontend, catalog, payments, auth, multi-term, database, deployment, or configurable policy engine.
- Learner/offering management is out of scope: data is seeded. No notifications (promoted/skipped
  learners learn their status via GET). No auth: anyone may drop anyone, and Dropped reveals the
  promoted/skipped ids — accepted for this scope.

## Assumptions (apply consistently)
- Prerequisite rule: learner is eligible iff completedCourses contains ALL offering prerequisites
  (empty prerequisites => everyone eligible). Ids and course codes are exact-match, case-sensitive,
  not trimmed. Having completed the offering's own course is not checked.
- Eligibility is checked on enroll AND re-checked at promotion time (it can change while waiting).
  Test seam: the in-memory learner store has a test-only method to replace a learner's
  completedCourses; the service always reads eligibility through the store (never caches it).
  Learner records are immutable; the store is a ConcurrentHashMap (replace = swap the record).
- Ineligible learner requesting enrollment: rejected (PrerequisiteNotMet), never waitlisted.
- Ineligible learner at waitlist head when a seat opens: SKIP-AND-REMOVE (removed, reported in
  Dropped.skipped); promotion continues with the next entry. Rejected alternative: skip-and-retain.
  One drop seats AT MOST one learner; it stops at the first eligible entry, so ineligible learners
  behind it stay on the waitlist. If none is eligible, the waitlist ends empty and the seat stays free.
- Duplicate enroll is idempotent: AlreadyEnrolled / AlreadyWaitlisted(position), no state change.
  (Consequence of check order: an already-enrolled/waitlisted learner who is now ineligible still gets
  Already*.)
- Drop of enrolled learner frees a seat and promotes; drop of waitlisted learner = leave waitlist,
  no promotion; anyone else -> NotEnrolled. Repeated drop -> NotEnrolled. Deliberate asymmetry with
  idempotent enroll: a second drop is a client error (409), not a silent success.
- Re-enroll after drop (or after being skipped) is a new request (back of the queue if full).
- Waitlist is unbounded. position is 1-based and is the CURRENT position at response time
  (it shifts as others leave or are promoted).
- Capacity is a fixed positive integer; capacity <= 0 fails fast in the offering constructor
  (IllegalArgumentException at seeding, not an InvalidRequest). Single JVM, state lost on restart.
- InvalidRequest: null / blank / whitespace-only learnerId, or missing/malformed request body.
- Enroll check order: invalid -> offering not found -> learner not found -> already enrolled ->
  already waitlisted -> prerequisite -> capacity.
- Drop check order: invalid -> offering not found -> learner not found -> enrolled (Dropped) ->
  waitlisted (LeftWaitlist) -> NotEnrolled.
- List ordering is deterministic: PrerequisiteNotMet.missing follows the offering's prerequisite order;
  Dropped.skipped follows waitlist order.

## Result types (sealed interfaces + records)
EnrollResult: Enrolled, Waitlisted(position), AlreadyEnrolled, AlreadyWaitlisted(position),
              PrerequisiteNotMet(missing), InvalidRequest(reason), NotFound(what)
DropResult:   Dropped(Optional<String> promoted, List<String> skipped), LeftWaitlist, NotEnrolled,
              InvalidRequest(reason), NotFound(what)
SnapshotResult: Found(OfferingSnapshot), InvalidRequest(reason), NotFound(what)
NotFound.what is "offering" or "learner".
OfferingSnapshot(offeringId, capacity, List<String> enrolled, List<String> waitlist) — copied under the
lock; waitlist in arrival order. Used by GET and by InvariantAssertions.
All CourseOffering reads and writes of mutable state require the offering lock (enforced); outside
code reads only via snapshot(). Drop is plan-then-apply: all LearnerDirectory lookups happen before
any state change, so a failing lookup leaves the offering untouched.

## HTTP
POST   /offerings/{offeringId}/enrollments              body {"learnerId": "..."}  -> EnrollResult
DELETE /offerings/{offeringId}/enrollments/{learnerId}                             -> DropResult
GET    /offerings/{offeringId}                                                      -> SnapshotResult
Status: Enrolled 201, Waitlisted 202 (request accepted, seat not yet granted), Already* 200,
        PrerequisiteNotMet 422, InvalidRequest 400, NotFound 404, Dropped/LeftWaitlist 200, NotEnrolled 409.
JSON body always carries an "outcome" discriminator (e.g. "ENROLLED", "WAITLISTED") plus the record's
fields; GET success uses outcome "OFFERING"; missing/malformed body -> 400 INVALID_REQUEST; Optional promoted is serialised as the id or null. Mapping lives in the controller, not the domain.

## Invariants (assert in every test via InvariantAssertions)
State invariants — hold for every observable snapshot (between operations, never mid-operation):
I1 enrolled <= capacity. I2 learner at most once across enrolled ∪ waitlist.
I3 waitlist non-empty => enrolled == capacity.
Transition invariants — checked from (before snapshot, result, after snapshot):
I4 waitlist keeps arrival order; promotion takes the earliest eligible entry; at most one seated per drop.
I5 every learner newly enrolled by the operation is eligible per the learner store at that moment.
I6 rejected operations do not change state. "Rejected" = AlreadyEnrolled, AlreadyWaitlisted,
   PrerequisiteNotMet, InvalidRequest, NotFound, NotEnrolled. (Dropped with skipped and no promotion
   DOES change state.)
API: assertInvariants(before, after, offering, learnerDirectory) — I1–I3 + only known learners on
`after`, plus I4/I5 between before and after; use it in every service/API test (one operation between
snapshots). assertUnchanged(before, after) — I6, on every rejected path. assertInvariants(snapshot,
capacity[, learnerDirectory]) — I1–I3 only, for domain tests and concurrency tests (many operations
between snapshots).

## Concurrency
One fair ReentrantLock (new ReentrantLock(true)) per offering, held for the entire enroll or
drop+promote operation (no check-then-act outside the lock). "Arrival order" means lock-acquisition
order, not HTTP receipt order. Snapshots are copied under the lock. Production equivalent: row lock on
the offering (SELECT ... FOR UPDATE) or optimistic versioning — documented, not built.

## Conventions
- Domain (com.coursewaitlist.domain) has no Spring imports; service is plain Java wired by Spring config;
  controller is a thin adapter.
- Test names: method_condition_expectedResult. One behaviour per test. Concurrency test classes are
  named *ConcurrencyTest.
- Do not commit; I review and commit each stage myself.
- Commands: ./mvnw test · ./mvnw test -Dtest='*ConcurrencyTest' · ./mvnw spring-boot:run
```
