# Limitations and follow-up risks

This lists limits **within the assessment's scope**: enroll, drop and FIFO waitlist promotion for one
offering, in memory. Features the brief excludes (frontend, catalog, payments, auth, database,
deployment, multiple terms, configurable policy) are out of scope and not repeated here, except where
their absence changes how in-scope behaviour should be read.

Design context is in [DESIGN.md](DESIGN.md). Items marked *(review #n)* come from the AI code review
pass recorded as AI-08 in [AI-USAGE.md](AI-USAGE.md), and were deferred.

## Behaviour by design

These are decisions, not bugs, but a user of the service may be surprised by them.

| Limit | Consequence |
|---|---|
| **Skip-and-remove is permanent.** A learner who is ineligible when they reach the head is removed. | If they become eligible again, they must re-enroll and join the back of the queue. Nobody tells them they were removed (no notifications); only the dropper's `Dropped.skipped` and the GET endpoint show it. |
| **`AlreadyWaitlisted` is returned even if the learner is now ineligible.** | The check order puts duplicates before the prerequisite check, so a waiting learner gets no warning that they will be skipped. |
| **Eligibility is read at one moment.** Promotion reads each learner's record once, while holding the offering lock, but the learner directory has its own synchronisation. | An eligibility change that races with a promotion is seen either before or after it, never half-applied. Which one wins depends on timing. |
| **"Arrival order" means lock-acquisition order.** | Two HTTP requests sent close together may be queued in a different order than the client sent them. The fair lock keeps the two orders close, but doesn't guarantee they match. |
| **Waitlist positions are current, not fixed.** | A `position` in a response is correct only at that moment. It shifts as others are promoted or leave. |
| **Ids match exactly.** | `L1` and `l1` are different learners. Surrounding spaces are not trimmed. |
| **No auth.** | Anyone can drop anyone, and `Dropped` shows other learners' ids. |

## Implementation limits

| Limit | Risk / follow-up |
|---|---|
| **In memory, single JVM.** State is lost on restart; two instances would each have their own state. | Running more than one instance would break every invariant across instances. The production design (row lock or optimistic versioning) is documented in DESIGN.md §6 but not built. |
| **One coarse lock per offering.** | Every enroll, drop and read of an offering waits for the same lock. Fine at this scale; a busy offering would serialise all traffic. |
| **`withLock` runs any code.** | Nesting one offering's lock inside another's could deadlock once there is more than one offering. Today there is one, and the javadoc warns against it. |
| **Unbounded waitlist; position lookup walks the queue.** | Memory grows with the queue, and `waitlistPosition` is O(n). Fine for course-sized queues. |
| **The learner directory must not be slow.** Lookups happen while the offering lock is held. | A slow `LearnerDirectory` (e.g. a remote one) would block every other operation on the offering. If a lookup throws, the drop is aborted with the offering untouched, but the client gets a 500. |
| **Test seam in production code.** `InMemoryLearnerDirectory.updateCompletedCourses` is public. | Needed to test eligibility changing while a learner waits. It isn't exposed over HTTP, but any code holding the directory can call it. |
| **Seed data is hard-coded** in `SeedDataConfig`. | Changing the offering or learners means a code change and restart. Learner and offering management are out of scope. |

## Gaps in error handling and tests (deferred review findings)

| Gap | Follow-up |
|---|---|
| Wrong content type (415), wrong method (405) and unexpected errors (500) return Spring's default error body, without `outcome` *(review #5)*. | Add a `@RestControllerAdvice` that wraps these in the same JSON shape. |
| No concurrency test changes eligibility while promotions run *(review #8)*. | Add a race between `updateCompletedCourses` and drops, and check that every promoted learner was eligible. |
| The aggregate's own guards are untested: seating when full, adding a learner twice, removal keeping order *(review #9)*. | Add direct `CourseOffering` tests. |
| Some boundaries are only partly covered: capacity 1 through the service, re-enroll when a seat is free, already waitlisted but now ineligible, two or more skips before a promotion (only in the concurrency test) *(review #10)*. | Add one service test each. |
| The I4 invariant check can't tell "skipped as ineligible" from "left the waitlist" when nobody is promoted *(review #11)*. | Pass the operation's result into the check. Drop tests currently assert `skipped` directly. |
| `WaitlistEntry.sequence` is assigned but never read or tested *(review #13)*. | FIFO order comes from the queue itself and is tested. Either assert the sequence or remove it until persistence needs it. |
| Enroll seats a newcomer whenever a seat is free, without checking that the waitlist is empty *(review #15)*. | Correct while I3 holds, and I3 is asserted in every test. A defensive check would surface a future I3 bug instead of letting newcomers jump the queue. |
| The concurrency tests cover only the case where eligible waiters outnumber drops. | When they run out, outcomes depend on thread order. An accounting test could cover it: drops without promotion = free seats at the end + direct enrolls. |
