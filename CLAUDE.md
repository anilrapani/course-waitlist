```markdown
# course-waitlist

Bounded assessment: enroll / drop / FIFO waitlist promotion for ONE course offering.
Java 21, Spring Boot (web only), JUnit 5 + AssertJ, Maven wrapper, in-memory storage.

## Scope (do not exceed)
- No frontend, catalog, payments, auth, multi-term, database, deployment, or configurable policy engine.
- Learner/offering management is out of scope: data is seeded.

## Assumptions (apply consistently)
- Prerequisite rule: learner is eligible iff completedCourses contains ALL offering prerequisites.
- Eligibility is checked on enroll AND re-checked at promotion time (it can change while waiting).
- Ineligible learner requesting enrollment: rejected (PrerequisiteNotMet), never waitlisted.
- Ineligible learner at waitlist head when a seat opens: SKIP-AND-REMOVE (removed, reported in
  Dropped.skipped); promotion continues with the next entry. Rejected alternative: skip-and-retain.
- Duplicate enroll is idempotent: AlreadyEnrolled / AlreadyWaitlisted(position), no state change.
- Drop of enrolled learner frees a seat and promotes; drop of waitlisted learner = leave waitlist,
  no promotion; anyone else -> NotEnrolled. Repeated drop -> NotEnrolled.
- Re-enroll after drop is a new request (back of the queue if full).
- Capacity is a fixed positive integer. Single JVM, state lost on restart.
- Enroll check order: invalid -> not found -> already enrolled -> already waitlisted -> prerequisite -> capacity.

## Result types (sealed interfaces + records)
EnrollResult: Enrolled, Waitlisted(position), AlreadyEnrolled, AlreadyWaitlisted(position),
              PrerequisiteNotMet(missing), InvalidRequest(reason), NotFound(what)
DropResult:   Dropped(Optional<String> promoted, List<String> skipped), LeftWaitlist, NotEnrolled,
              InvalidRequest(reason), NotFound(what)
HTTP: Enrolled 201, Waitlisted 202, Already* 200, PrerequisiteNotMet 422, InvalidRequest 400,
      NotFound 404, Dropped/LeftWaitlist 200, NotEnrolled 409.

## Invariants (assert in every test via InvariantAssertions)
I1 enrolled <= capacity. I2 learner at most once across enrolled ∪ waitlist.
I3 waitlist non-empty => enrolled == capacity. I4 waitlist keeps arrival order; promotion takes earliest
eligible. I5 every enrolled learner was eligible when seated. I6 rejected operations do not change state.

## Concurrency
One ReentrantLock per offering, held for the entire enroll or drop+promote operation (no check-then-act
outside the lock). Snapshots are copied under the lock. Production equivalent: row lock on the offering
(SELECT ... FOR UPDATE) or optimistic versioning — documented, not built.

## Conventions
- Domain (com.coursewaitlist.domain) has no Spring imports; service is plain Java wired by Spring config;
  controller is a thin adapter.
- Test names: method_condition_expectedResult. One behaviour per test.
- Do not commit; I review and commit each stage myself.
- Commands: ./mvnw test · ./mvnw test -Dtest='*Concurrency*' · ./mvnw spring-boot:run
```