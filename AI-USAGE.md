```markdown
# AI Prompt & Use Record

Tool: Claude Code (VS Code extension), model: Claude Opus 5.5 (claude-opus-5-5). Dates: 2026-12-13 – <fill in>.

## How I used AI
<2–4 sentences, written yourself at the end: what AI generated, what you decided, how you verified.>

## Summary
| # | Activity | Decision | Verified by |
|---|----------|----------|-------------|
| AI-01 & AI-02 | Requirement analysis | EDITED — gaps folded into CLAUDE.md; 4 open choices decided by me | Read review against brief; re-read updated CLAUDE.md |
| AI-03 | Domain layer + `enroll` service | EDITED — accepted code; chose lock-guarded public mutators when my two prompts conflicted | `./mvnw test` 31/31 green; <my code review> |
| AI-04 | Enroll path + test | EDITED — chose lock-guarded public mutators when AI-03 and AI-04 prompts conflicted | `./mvnw test` 31/31 green; <my code review> | 
| AI-05 | Drop + promotion + skip policy | <ACCEPTED / EDITED — fill in> | `./mvnw test` 49/49 green; I4/I5 asserted in every drop test; <my code review> |
| AI-06 | Concurrency tests | <ACCEPTED / EDITED — fill in>; no production locking change (no race found) | 60/60 runs green ×20 repeats; with locking removed 41/60 fail; <my code review> |
| AI-07 | Thin REST API + seed data | <ACCEPTED / EDITED — fill in>; JSON key "outcome" (my prompt) replaced "status" (CLAUDE.md) | `./mvnw clean test` 129/129 green; <my code review> |
| AI-08 | AI code review pass + fixes | EDITED — 8 of 15 findings fixed (7 chosen, plus nit 14 done along the way), 7 deferred | `./mvnw test` 146/146 green; atomicity test shown to fail on the old drop order; <my code review> |


## Entries

### AI-01 · Requirement analysis
- **Prompt:** "Read CLAUDE.md. Before any code: act as a reviewer of the assessment brief summarised there.
  List (1) ambiguities in the enroll / drop / FIFO-waitlist requirements, (2) edge cases that tests
  must cover, and (3) any place where my stated assumptions in CLAUDE.md are inconsistent or incomplete.
  Do not write code. Answer as a numbered list."
- **Response summary:** Numbered review: 14 ambiguities (offering id in API, waitlist bound, position
  semantics, arrival order under concurrency, how eligibility can change while waiting, id case/trim,
  empty prerequisites, order of `missing`, InvalidRequest scope, info disclosure, notifications, read
  model, HTTP shape, 202 semantics); 24 test edge cases (enroll, drop/promotion incl. skip-and-remove
  chains, concurrency, HTTP mapping); 12 CLAUDE.md gaps. Key gaps: no drop check order; seeded immutable
  learners made the promotion re-check unreachable; I4–I6 are transition properties, not single-snapshot
  checks; "rejected" in I6 undefined; list orderings unpinned.
- **Decision:** EDITED — accepted the review, then chose among options it raised:
  test-only learner store as eligibility seam; fair `ReentrantLock(true)` (arrival order = lock order);
  offering id in URL (`/offerings/{id}/enrollments`); add `GET /offerings/{id}` snapshot endpoint.
  Also adopted its defaults: drop check order, 1-based current position, unbounded waitlist, pinned
  `missing`/`skipped` order, capacity ≤ 0 fails fast, state vs transition invariant split.
  AI-chosen details to confirm: offering-not-found checked before learner-not-found; ids exact-match
  (case-sensitive, untrimmed); completing the offering's own course not checked.
- **Files / decisions informed:** `CLAUDE.md` (Assumptions, Result types, new HTTP section, Invariants,
  Concurrency, Conventions); drives the later domain, service, InvariantAssertions and test design.
- **Verification:** Read the review against the original brief; re-read the updated CLAUDE.md to
  confirm each section-3 gap is resolved or marked out of scope. No code yet, so nothing executable.

### AI-02 · Design draft
- **Prompt:** "Create DESIGN.md with these sections, filled from CLAUDE.md, kept to ~2 pages:
  1 Scope & service boundary, 2 Assumptions (table: decision / rationale / rejected alternative),
  3 Domain model & result types, 4 Invariants I1–I6, 5 Enrollment & promotion rules (with the
  ineligible-at-head policy), 6 Concurrency & persistence (incl. production equivalent), 7 API,
  8 Tradeoffs. Leave section 7 as "TBD" — the API is built later."
- **Response summary:** DESIGN.md (~110 lines) with all eight sections; §7 left as TBD. §2 is a
  13-row assumptions table. Only skip-and-retain came from CLAUDE.md as a rejected alternative; the
  other rejected alternatives were written by Claude. §6 adds two production details not in CLAUDE.md:
  a sequence number per waitlist entry, and retry on optimistic-version conflict. §8 lists 8 tradeoffs
  (Claude's wording, based on decisions already in CLAUDE.md).
- **Decision:** <ACCEPTED / EDITED — fill in, incl. whether you kept the §6 additions>
- **Files / decisions informed:** `DESIGN.md`. Later edit (during AI-03): the §4 paragraph naming the
  invariant helpers was updated to `assertInvariants` / `assertUnchanged` / `assertTransition`.
- **Verification:** <Fill in: e.g. checked each section against CLAUDE.md, length ~2 pages.>

### AI-03 · Domain layer and `EnrollmentService.enroll`
- **Prompt 1 (domain):** "Implement the domain layer per CLAUDE.md in package com.coursewaitlist.domain,
  plain Java (no Spring):
  - Learner record and a LearnerDirectory interface + InMemoryLearnerDirectory that allows updating a
    learner's completed courses (eligibility can change while waiting).
  - WaitlistEntry record (learnerId, sequence, joinedAt).
  - CourseOffering aggregate: id, capacity (>0, validated), prerequisites, enrolled (LinkedHashSet),
    waitlist (ArrayDeque), sequence counter. Expose read-only views; mutation only via package-private
    methods used by the service.
  - Sealed interfaces EnrollResult and DropResult with record variants exactly as listed in CLAUDE.md.
  - OfferingSnapshot record (capacity, enrolled list, waitlist list in order).
  - OfferingRepository interface + InMemoryOfferingRepository.
  No service logic yet. Add small unit tests for CourseOffering construction validation."
- **Prompt 2 (enroll):** "Implement EnrollmentService.enroll(offeringId, learnerId) in
  com.coursewaitlist.service per CLAUDE.md. Check order: invalid input -> offering/learner not found ->
  already enrolled -> already waitlisted -> prerequisite -> capacity (enroll or waitlist). No state change
  on any rejected path. Use one ReentrantLock per offering held for the whole operation (CLAUDE.md
  concurrency rule). Write EnrollmentServiceEnrollTest (JUnit 5, AssertJ) covering: seat available,
  full -> waitlisted with position, duplicate while enrolled, duplicate while waitlisted (same position),
  prerequisite failure (missing courses listed, not waitlisted), blank/null learner, unknown learner,
  unknown offering. Add a test helper InvariantAssertions.assertInvariants(snapshot, capacity,
  learnerDirectory?) checking I1, I2, I3, I6-relevant state, and call it at the end of every test."
- **Response summary:**
  - Domain: immutable `Learner`; `InMemoryLearnerDirectory` (ConcurrentHashMap, `updateCompletedCourses`
    as test seam); `WaitlistEntry` (FIFO by offering-assigned sequence, `joinedAt` informational);
    `CourseOffering` (validates id/capacity/prerequisites, rejects duplicate prerequisites; read-only
    views; mutators guard I1/I2); nested sealed `EnrollResult`/`DropResult` records; `OfferingSnapshot`
    (includes `offeringId` per CLAUDE.md); seeded `InMemoryOfferingRepository`.
  - Prompts conflicted: prompt 1 made mutators package-private in `domain`, prompt 2 put the service in
    `service`. Claude asked; I chose **lock-guarded public mutators**: fair `ReentrantLock(true)` lives
    on `CourseOffering`, `withLock(...)` wraps whole operations, mutators throw `IllegalStateException`
    unless the caller holds the lock; `snapshot()` locks itself. Added `missingPrerequisites(learner)`
    to the domain (prerequisite order) for reuse at promotion.
  - Service: blank/null ids and unknown offering resolved before locking; learner lookup, duplicate
    checks, prerequisite check and seat/waitlist all inside the lock. Injected `Clock`.
  - Tests: `InvariantAssertions.assertInvariants(snapshot, capacity[, learnerDirectory])` (fixed
    capacity, I1–I3, only known learners in state) and `assertUnchanged(before, after)` (I6), used in
    every test. `CourseOfferingTest` (12: construction validation, lock guard);
    `EnrollmentServiceEnrollTest` (18: all requested cases plus blank offering id, invalid-before-
    not-found and offering-before-learner precedence, already-enrolled-but-now-ineligible).
  - Doc sync: CLAUDE.md and DESIGN.md lines naming `assertStateInvariants` updated to the new helper names.
- **Decision:** EDITED — accepted the generated code; resolved the visibility conflict myself (above).
  AI additions to confirm: duplicate prerequisites rejected; extra precedence tests; helper renamed.
- **Files / decisions informed:** `src/main/java/com/coursewaitlist/domain/*`,
  `src/main/java/com/coursewaitlist/service/EnrollmentService.java`,
  `src/test/java/com/coursewaitlist/domain/{CourseOfferingTest,InvariantAssertions}.java`,
  `src/test/java/com/coursewaitlist/service/EnrollmentServiceEnrollTest.java`, CLAUDE.md, DESIGN.md.
- **Verification:** `./mvnw test`: 31 tests, 0 failures (run by Claude). Domain grep shows no Spring
  imports. <Fill in: your own review of the code / anything you changed.>

### AI-05 · Drop + promotion + skip policy
- **Prompt:** "Implement EnrollmentService.drop(offeringId, learnerId) per CLAUDE.md, under the same
  per-offering lock:
  - enrolled learner: remove, then promote: poll waitlist head; re-check prerequisites against the
    LearnerDirectory NOW; if eligible enroll it and stop; if ineligible remove it (skip-and-remove policy),
    record it in the skipped list, continue. Return Dropped(promoted, skipped).
  - waitlisted learner: remove from queue, keep others' order, return LeftWaitlist (no promotion).
  - otherwise NotEnrolled; invalid/unknown -> InvalidRequest / NotFound. No mutation on rejected paths.
  Tests (EnrollmentServiceDropTest): FIFO promotion (A,B,C queued, drop -> A enrolled, B,C order kept),
  skip ineligible head then promote next, all waitlisted ineligible -> seat stays open and waitlist empty,
  repeated drop -> second returns NotEnrolled and no second promotion, drop of never-enrolled learner,
  leave waitlist, re-enroll after drop goes to back of queue, invalid input. assertInvariants in every test,
  now including I4 and I5."
- **Response summary:**
  - Service: `drop` follows the CLAUDE.md drop check order (invalid -> offering not found -> learner not
    found -> enrolled -> waitlisted -> NotEnrolled). Blank ids and an unknown offering are resolved before
    locking; everything else, including promotion, runs inside the offering's `withLock`. Promotion polls
    the head, reads eligibility from the `LearnerDirectory` at that moment, seats the first eligible
    learner and stops (at most one seated per drop); ineligible heads are removed and returned in
    `skipped` in waitlist order; if none is eligible, the waitlist ends empty and the seat stays free.
    A learner missing from the directory counts as ineligible (fallback only; learners are never deleted).
  - Invariants: new overload `InvariantAssertions.assertInvariants(before, after, offering, learners)`.
    It runs I1–I3 and the known-learner check on `after`, plus I4 (learners already waiting keep relative
    order, new entries join at the back, at most one newly seated, every entry ahead of a promoted learner
    was removed and is ineligible) and I5 (every newly seated learner is eligible). It takes the offering
    instead of a capacity because I5 needs the prerequisites, which the snapshot does not carry.
  - Tests: `EnrollmentServiceDropTest` (18): all requested cases, plus an ineligible learner behind the
    promoted one staying on the waitlist, drop with an empty waitlist, unknown learner, unknown offering
    and blank offering ids. Every test calls the before/after check; rejected paths also call
    `assertUnchanged`.
  - Limits flagged by Claude: the I4 check cannot prove that learners removed with *no* promotion were
    ineligible (from snapshots alone that looks like a learner leaving), so the all-ineligible test asserts
    `skipped` directly. The enroll tests still use the after-only helper. CLAUDE.md and DESIGN.md still
    name the I4/I5 helper `assertTransition(before, result, after, learnerDirectory)`.
- **Decision:** <ACCEPTED / EDITED — fill in, incl. whether to update CLAUDE.md / DESIGN.md helper name
  and move the enroll tests to the before/after check>
- **Files / decisions informed:** `src/main/java/com/coursewaitlist/service/EnrollmentService.java`
  (`drop`, `promote`), `src/test/java/com/coursewaitlist/domain/InvariantAssertions.java` (I4/I5 overload),
  `src/test/java/com/coursewaitlist/service/EnrollmentServiceDropTest.java`.
- **Verification:** `./mvnw test`: 49 tests, 0 failures (run by Claude). <Fill in: your own review of
  the code / anything you changed.>

### AI-06 · Concurrency tests
- **Prompt:** "Add EnrollmentConcurrencyTest using ExecutorService + CountDownLatch start gate,
  @RepeatedTest(20):
  1) 50 distinct eligible learners enroll concurrently into capacity 10 -> exactly 10 Enrolled,
     40 Waitlisted, waitlist positions 1..40 unique, invariants hold.
  2) same learner sends 20 concurrent enroll requests -> exactly one record (1 Enrolled, rest AlreadyEnrolled).
  3) interleaved concurrent drops of enrolled learners and new enrolls -> invariants hold and number of
     promotions equals number of successful drops while the waitlist had eligible learners.
  Use timeouts so a deadlock fails the test instead of hanging. Do not change production locking unless a
  test exposes a real race — if so, explain it before changing."
- **Response summary:**
  - Harness: one thread per task; a `CountDownLatch` start gate releases all tasks at once; every wait
    has a 5-second timeout (start gate, `Future.get`, pool termination) and each repetition has a
    15-second `@Timeout`, so a deadlock fails instead of hanging.
  - Test 1: 50 learners into capacity 10 -> exactly 10 `Enrolled`; positions are exactly 1..40; each
    reported position matches the learner's real place in the final queue; I1–I3 hold.
  - Test 2: same learner × 20 -> 1 `Enrolled`, 19 `AlreadyEnrolled`; learner in state exactly once.
  - Test 3: 10 seated, 20 waiting (5 made ineligible while waiting, so 15 eligible > 10 drops). Run all at
    once: each seated learner dropped twice, 10 eligible newcomers enroll, 5 ineligible newcomers try.
    Asserts: one `Dropped` + one `NotEnrolled` per seated learner; promotions == successful drops (10),
    no duplicates; promoted = first 10 eligible waiters (FIFO); skipped = exactly W01, W05, W09; all
    eligible newcomers `Waitlisted`, ineligible ones `PrerequisiteNotMet`; final queue keeps the remaining
    waiters in order with newcomers at the back; I1–I3 hold.
  - No production code changed: all 60 runs passed, so no race was exposed.
  - Mutation check (by Claude, then reverted): with locking removed from `CourseOffering` (`withLock`
    not locking, lock-held guard disabled), 41/60 runs failed (test 1: 8, test 2: 19, test 3: 14), via
    wrong counts/order or the domain's own duplicate/capacity guards throwing. File restored
    byte-identical to HEAD; full suite re-run green.
  - Limits flagged by Claude: test 3 only covers eligible waiters outnumbering drops (when they run
    out, outcomes depend on thread order; an accounting-identity test could cover it). The concurrency
    tests check I1–I3 at the end, not the per-operation I4/I5 overload, because that assumes one
    operation between snapshots.
- **Decision:** <ACCEPTED / EDITED — fill in, incl. whether to add the eligible-waiters-run-out test>
- **Files / decisions informed:** `src/test/java/com/coursewaitlist/service/EnrollmentConcurrencyTest.java`.
  Production locking unchanged.
- **Verification:** `./mvnw test -Dtest='*ConcurrencyTest'`: 60 runs, 0 failures; full `./mvnw test`:
  109 tests, 0 failures (run by Claude). Mutation check as above. <Fill in: your own review.>

### AI-08 · AI code review pass
- **Prompt 1 (review):** "Review the whole codebase as a strict senior reviewer against CLAUDE.md and the
  acceptance criteria. Focus on: state corruption on rejected paths, check-then-act outside the lock,
  eligibility not re-checked at promotion, FIFO order violations, missing tests per AC6. List findings
  with severity and file:line. Do not change code yet."
- **Prompt 2 (fix):** "fix below / Must fix: 1, 2, 3. / Should fix: 4, 6, 7, then 12, the quick doc fix."
- **Response summary:** No High-severity bugs. Claude found no problems in the four focus areas on
  normal paths: rejected paths return before any change, all checks run under the offering lock,
  eligibility is re-read at promotion, and FIFO holds. It reported 15 findings: 3 Medium, 8 Low and
  4 Nit. "AC6" is not defined in the repo, so test gaps were mapped to CLAUDE.md and the AI-01 edge
  cases instead.

| # | Severity | Finding | Accepted / rejected | Why |
|---|---|---|---|---|
| 1 | Medium | A drop is not atomic if an exception is thrown partway through: the seat and waitlist head were removed before the directory lookup, with no rollback | Accepted — fixed | Breaks I6 on an error path. Fixed by plan-then-apply: all lookups first, then in-memory changes. A new test makes the directory throw and asserts nothing changed; it fails on the old order. |
| 2 | Medium | Reads of offering state didn't require the lock; live `enrolled()`/`waitlist()` views could escape it | Accepted — fixed | Leaves room for check-then-act and `ConcurrentModificationException`. Reads now require the lock; live views removed; `snapshot()` is the only unlocked read. |
| 3 | Medium | Enroll tests checked only I1–I3; `SeededApiTest` checked no invariants | Accepted — fixed | CLAUDE.md requires invariants in every test. Enroll and seeded-API tests now use the before/after I4/I5 check. |
| 4 | Low | `GET /offerings/%20` returned 404 instead of 400 | Accepted — fixed | Broke the "invalid before not found" check order. New sealed `SnapshotResult` keeps the controller free of logic. |
| 5 | Low | Wrong content type (415), wrong method (405) and unexpected 500 return Spring's default body with no `outcome` | Rejected (deferred) | Low severity; not in this fix pass. <your reason> |
| 6 | Low | No test for a skipped learner re-enrolling | Accepted — fixed | Pins down the main cost of skip-and-remove. Two tests: still ineligible -> `PrerequisiteNotMet`; eligible again -> back of queue. |
| 7 | Low | `AlreadyWaitlisted(position)` never checked after positions shift | Accepted — fixed | CLAUDE.md says position is current. Two tests: after head promoted, after someone ahead leaves. |
| 8 | Low | No concurrency test changes eligibility during promotion | Rejected (deferred) | Low severity; not in this fix pass. <your reason> |
| 9 | Low | The domain's own guards (seat when full, duplicate entry, removal keeps order) are untested | Rejected (deferred) | Low severity; not in this fix pass. <your reason> |
| 10 | Low | Boundaries half covered: capacity 1 via the service, re-enroll when a seat is free, already waitlisted but now ineligible, chains of 2+ skips | Rejected (deferred) | Low severity; not in this fix pass. <your reason> |
| 11 | Low | The I4 check can't tell "skipped" from "left the waitlist" when nobody is promoted | Rejected (deferred) | Known limit, documented since AI-05; drop tests assert `skipped` directly. <your reason> |
| 12 | Nit | CLAUDE.md and DESIGN.md named a helper `assertTransition` that was never built | Accepted — fixed | Instructions file must match the code. Both docs now name the real helpers; no `assertTransition` left. |
| 13 | Nit | `WaitlistEntry.sequence` assigned but never used or tested | Rejected (deferred) | Nit; FIFO comes from the deque and is tested. <your reason> |
| 14 | Nit | `withLock` accepts any code, so nested locks across offerings could deadlock | Accepted — done during fix 2 | Javadoc note added to `CourseOffering`; with one offering it can't happen. |
| 15 | Nit | Enroll seats a newcomer whenever a seat is free without checking the waitlist is empty (relies on I3) | Rejected (deferred) | Nit; correct while I3 holds, and I3 is asserted in every test. <your reason> |

- **Other changes in the fix pass:** new public sealed type `SnapshotResult` (beyond the two result
  types CLAUDE.md originally listed); `CourseOffering` public API narrowed (live views removed, nothing
  outside tests used them); `EnrollmentResponses.notFound` made private; CLAUDE.md and DESIGN.md
  updated for `SnapshotResult`, the enforced lock rule, plan-then-apply drops and GET 400.
- **Decision:** EDITED — I chose which findings to fix (1, 2, 3, 4, 6, 7, 12); the rest are deferred.
- **Files / decisions informed:** `CourseOffering.java`, `SnapshotResult.java` (new),
  `EnrollmentService.java`, `EnrollmentController.java`, `EnrollmentResponses.java`;
  tests `CourseOfferingTest`, `EnrollmentServiceEnrollTest`, `EnrollmentServiceDropTest`,
  `EnrollmentServiceSnapshotTest` (new), `EnrollmentControllerTest`, `SeededApiTest`; CLAUDE.md, DESIGN.md.
- **Verification:** `./mvnw clean test`: 146 tests, 0 failures (run by Claude). Mutation check: freeing
  the seat before the lookups made exactly the new atomicity test fail; code restored afterwards.
  <Fill in: your own review.>
```