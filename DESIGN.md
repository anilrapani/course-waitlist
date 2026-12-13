# course-waitlist — Design

Final design for this assessment. Known limits and follow-up risks are listed in
[LIMITATIONS.md](LIMITATIONS.md); how to build and run it is in [README.md](README.md).

## 1. Scope & service boundary

A service that handles **enroll**, **drop** and **FIFO waitlist promotion** for one course offering.

- **In scope:** prerequisite eligibility, the capacity limit, waitlist ordering, and promotion when a seat frees up.
- **Out of scope:**
  - frontend, catalog, payments, auth, multiple terms, database, deployment, configurable policy
  - learner and offering management (data is seeded)
  - notifications (learners see their status through the read endpoint)
- **Boundary:** the domain (`com.coursewaitlist.domain`) is plain Java with no Spring imports. Each
  offering aggregate owns its state and its lock. A plain Java service (`com.coursewaitlist.service`)
  holds the policy (check order, eligibility, promotion) and runs every operation under the offering's
  lock. Spring config (`com.coursewaitlist.config`) wires it up and seeds data. The controller
  (`com.coursewaitlist.web`) is a thin adapter that maps results to HTTP.
- **Runtime:** Java 21, a single JVM, in-memory storage. State is lost on restart.

## 2. Assumptions

| Decision | Rationale | Rejected alternative |
|---|---|---|
| A learner is eligible iff `completedCourses` ⊇ all of the offering's prerequisites. An empty prerequisite set means everyone is eligible. | The simplest rule the brief supports. | Partial credit, or "any of" rules |
| Eligibility is checked on enroll **and** checked again at promotion. | Eligibility can change while a learner waits. Seating someone who is now ineligible would break I5. | Check only on enroll |
| An ineligible enroll request is rejected with `PrerequisiteNotMet` and never waitlisted. | Waitlisting a learner who cannot be seated wastes queue positions. | Waitlist them anyway and check at promotion |
| An ineligible learner at the head of the waitlist is **skipped and removed**. | Keeps the queue made up of learners who can actually be seated. Promotion stays O(skipped). | Skip and retain: the learner keeps their place and is checked again on every later promotion |
| A duplicate enroll is idempotent: `AlreadyEnrolled` / `AlreadyWaitlisted(position)`, with no state change. | Clients can safely retry. | Return an error, or move the learner to the back |
| A repeated drop returns `NotEnrolled` (409). | Dropping a seat you don't hold is a client error. This is a deliberate asymmetry with enroll. | Repeated drop is a silent success |
| Re-enrolling after a drop or a skip is a new request. | Leaving forfeits your place in the queue. | Restore the old position |
| The waitlist is unbounded. `position` is 1-based and is the learner's current position. | The brief sets no cap. Positions shift as others leave. | A capped waitlist, or a fixed ticket number |
| Capacity is a fixed positive integer. A value ≤ 0 fails when the offering is created. | Capacity is a domain invariant, not user input. | Allow changing capacity at runtime |
| Ids and course codes match exactly: case-sensitive and not trimmed. | No normalization rules are given. Matching exactly avoids silent merges. | Normalize ids and codes |
| Check order for **enroll:** invalid → offering not found → learner not found → already enrolled → already waitlisted → prerequisite → capacity. | Deterministic results. Idempotent replies come before the eligibility check. | Check eligibility first |
| Check order for **drop:** invalid → offering not found → learner not found → enrolled → waitlisted → `NotEnrolled`. | Deterministic results that mirror enroll. | — |
| There is no auth, so anyone can drop anyone, and `Dropped` shows other learners' ids. | Auth is out of scope. | — |

## 3. Domain model & result types

- **Learner** (immutable): `id` and `completedCourses`. Learners live in an in-memory store backed by a
  `ConcurrentHashMap`. Tests can replace a learner's record to change their eligibility.
- **CourseOffering** (aggregate): `id`, `capacity`, `prerequisites` (ordered), the `enrolled` set
  (seating order), the `waitlist` (a FIFO queue of `WaitlistEntry`), and one fair `ReentrantLock`.
  Its methods guard I1 and I2 and refuse to run unless the caller holds the lock (§6).
- **WaitlistEntry**`(learnerId, sequence, joinedAt)`: `sequence` is assigned by the offering and strictly
  increasing; `joinedAt` is informational.
- **OfferingSnapshot**`(offeringId, capacity, enrolled, waitlist)`: an immutable copy taken under the lock.
- **LearnerDirectory** and **OfferingRepository**: lookup interfaces with seeded in-memory
  implementations.

Results are sealed interfaces implemented by records, so callers must handle every outcome:

```
EnrollResult: Enrolled | Waitlisted(position) | AlreadyEnrolled | AlreadyWaitlisted(position)
              | PrerequisiteNotMet(missing) | InvalidRequest(reason) | NotFound(what)
DropResult:   Dropped(Optional<String> promoted, List<String> skipped) | LeftWaitlist | NotEnrolled
              | InvalidRequest(reason) | NotFound(what)
SnapshotResult: Found(OfferingSnapshot) | InvalidRequest(reason) | NotFound(what)
```

`missing` follows the offering's prerequisite order. `skipped` follows waitlist order.
`NotFound.what` ∈ {`offering`, `learner`}.

## 4. Invariants I1–I6

**State invariants.** These hold for every observable snapshot. They are not required to hold in the
middle of an operation.

- **I1** enrolled ≤ capacity.
- **I2** A learner appears at most once across enrolled ∪ waitlist.
- **I3** If the waitlist is non-empty, then enrolled = capacity.

**Transition invariants.** These are checked from the snapshot before an operation, its result, and the
snapshot after it.

- **I4** The waitlist keeps arrival order. Promotion takes the earliest eligible entry and seats at most
  one learner per drop.
- **I5** Every learner newly enrolled by an operation is eligible at that moment.
- **I6** Rejected operations do not change state. Rejected means: `Already*`, `PrerequisiteNotMet`,
  `InvalidRequest`, `NotFound`, `NotEnrolled`. A `Dropped` result with skipped learners and nobody
  promoted *does* change state.

Every test asserts these through `InvariantAssertions`:
- `assertInvariants(before, after, offering, learnerDirectory)` checks I1–I3 and that only known learners
  are in state on `after`, plus I4 and I5 between `before` and `after`. Service and API tests use it,
  with one operation between the two snapshots.
- `assertUnchanged(before, after)` checks I6. Every rejected-path test uses it.
- `assertInvariants(snapshot, capacity[, learnerDirectory])` checks I1–I3 only. Domain tests and
  concurrency tests use it; the concurrency tests run many operations between snapshots, so they
  check FIFO order and promoted learners' eligibility directly instead.

## 5. Enrollment & promotion rules

**Enroll.** After the checks in §2:
1. If a seat is free, the learner is enrolled (`Enrolled`).
2. Otherwise the learner is appended to the waitlist (`Waitlisted(position)`).

By I3, a free seat implies an empty waitlist, so a new learner can never jump the queue.

**Drop by an enrolled learner.** The learner is removed and one seat is freed. Promotion then works
through the waitlist from the head:
- If the head is **eligible** at that moment, it is seated and promotion stops.
- If the head is **ineligible**, it is removed, added to `skipped`, and the next entry is checked.
- If the queue empties without finding an eligible learner, the seat stays free.

The result is `Dropped(promoted, skipped)`. Ineligible learners behind the promoted one stay on the
waitlist; they are only checked when they reach the head.

The drop is **planned, then applied**. Every eligibility lookup happens first, while nothing has changed.
Only then is the seat freed, the skipped learners removed and the promoted learner seated. These steps
are in-memory and cannot fail while the invariants hold. So if the learner directory throws mid-lookup,
the offering is left exactly as it was.

**Drop by a waitlisted learner.** The learner leaves the waitlist and nobody is promoted (`LeftWaitlist`).
The learners behind them each move up one position. By I3, no seat was free, so there is nothing to fill.

**Drop by anyone else:** `NotEnrolled`.

## 6. Concurrency & persistence

- **One fair `ReentrantLock(true)` per offering.** It is held for the whole enroll, or the whole drop plus
  promotion. Nothing is checked outside the lock and then acted on inside it.
- **Arrival order** is the order in which requests acquire the lock, not the order the HTTP server
  received them. A fair lock keeps the two orders close.
- **The lock rule is enforced, not just documented.** Every `CourseOffering` read or write of mutable
  state throws `IllegalStateException` unless the caller holds that offering's lock. Code outside the
  lock reads state only through `snapshot()`, which takes the lock itself.
- **Snapshots** are copied while the lock is held, so readers never see a half-finished operation.
- **Eligibility reads** use immutable learner records in a `ConcurrentHashMap`. Each read sees one
  complete record.
- **Persistence:** in memory only. State is lost on restart.
- **Production equivalent** (documented, not built): store the offering and waitlist as rows. Either
  lock the offering row (`SELECT … FOR UPDATE`) for the whole transaction, or use optimistic versioning
  (a version column, retrying on conflict). Persist each waitlist entry's `sequence` so that FIFO order
  doesn't depend on insert timing.

## 7. API

`EnrollmentController` is a thin adapter: it parses the request, calls `EnrollmentService` and maps the
result. Every JSON body has an `outcome` field plus that result's fields. The mapping is an exhaustive
`switch` over the sealed result types, so adding a variant fails compilation until it is mapped.

| Method & path | Request | Outcome | Status | Body fields besides `outcome` |
|---|---|---|---|---|
| `POST /offerings/{offeringId}/enrollments` | `{"learnerId": "..."}` | `ENROLLED` | 201 | — |
| | | `WAITLISTED` | 202 | `position` (1-based, current) |
| | | `ALREADY_ENROLLED` | 200 | — |
| | | `ALREADY_WAITLISTED` | 200 | `position` |
| | | `PREREQUISITE_NOT_MET` | 422 | `missing` (prerequisite order) |
| | | `INVALID_REQUEST` | 400 | `reason` (blank id, missing or malformed body) |
| | | `NOT_FOUND` | 404 | `what`: `offering` or `learner` |
| `DELETE /offerings/{offeringId}/enrollments/{learnerId}` | — | `DROPPED` | 200 | `promoted` (id or `null`), `skipped` (waitlist order) |
| | | `LEFT_WAITLIST` | 200 | — |
| | | `NOT_ENROLLED` | 409 | — |
| | | `INVALID_REQUEST` | 400 | `reason` |
| | | `NOT_FOUND` | 404 | `what` |
| `GET /offerings/{offeringId}` | — | `OFFERING` | 200 | `offeringId`, `capacity`, `enrolled` (seating order), `waitlist` (arrival order) |
| | | `INVALID_REQUEST` | 400 | `reason` (blank offering id) |
| | | `NOT_FOUND` | 404 | `what`: `offering` |

**Why 202 for `WAITLISTED`:** the request is accepted but the seat isn't granted yet. It may be granted
later, by promotion.

Errors that never reach the controller's mapping (wrong content type 415, wrong method 405, unexpected
500) use Spring's default error body, without `outcome`. See [LIMITATIONS.md](LIMITATIONS.md).

**Seed data** (`SeedDataConfig`, in memory, reset on restart): offering `CS201`, capacity 2, prerequisite
`CS101`. Learners `L1`–`L4` and `L6` have completed `CS101`; `L5` has not.

## 8. Tradeoffs

- **Skip-and-remove vs. skip-and-retain.** Removing ineligible learners keeps the queue clean and
  promotion fast. A learner who becomes eligible again must re-join at the back. Retaining them would be
  fairer to that learner, but each promotion would re-check the same blocked entries over and over.
- **Rejecting ineligible enrolls vs. waitlisting them.** Rejecting gives clear immediate feedback.
  However, a learner who is about to finish a prerequisite cannot reserve a place in the queue.
- **One coarse lock vs. finer-grained locking.** One lock per offering is simple and easy to show
  correct. It serializes all operations on that offering, which is fine for one offering in a single
  JVM. It would not scale across nodes; that needs the database-level equivalent described in §6.
- **Fair vs. non-fair lock.** A fair lock gives predictable FIFO order but lower throughput. Here,
  predictable order matters more.
- **Sealed result types vs. exceptions.** Every outcome is a typed value that callers must handle. The
  cost is more types and a mapping layer in the controller.
- **`Optional` as a record field (`Dropped.promoted`).** It makes "nobody promoted" explicit, though
  `Optional` is not usually used for fields. It needs explicit JSON mapping.
- **In memory vs. persistent storage.** Keeping state in memory keeps the assessment bounded. Durability
  and multi-instance deployment are deferred to the production equivalent in §6.
- **Asymmetric idempotency.** A repeated enroll succeeds quietly, but a repeated drop returns 409. This
  favours safe retries for enroll and surfaces client errors for drop.
- **Lock on the aggregate vs. in the service.** Putting the lock on `CourseOffering` lets the aggregate
  enforce it: its methods are public but throw unless the caller holds the lock, so the service can live
  in its own package. The cost is that `withLock` accepts any code, so callers must not nest a second
  offering's lock inside it.
- **Plan-then-apply drops.** Doing every eligibility lookup before changing anything means a failing
  lookup leaves the offering untouched, with no rollback code. The cost is walking the waitlist head
  twice (once to plan, once to apply).

## 9. Testing

Every service and API test asserts the invariants through `InvariantAssertions` (§4); every
rejected-path test also asserts no state change (I6).

| Test class | What it covers |
|---|---|
| `CourseOfferingTest` | Construction validation; the lock rule for reads and writes. |
| `EnrollmentServiceEnrollTest` | Every enroll outcome and the enroll check order. |
| `EnrollmentServiceDropTest` | Drop, FIFO promotion, skip-and-remove, leaving the waitlist, positions after shifts, re-enrolling after drop or skip, and atomicity when the learner directory fails. |
| `EnrollmentServiceSnapshotTest` | The read path: found, invalid id, unknown offering. |
| `EnrollmentConcurrencyTest` | `@RepeatedTest(20)` races with a start gate and timeouts: 50 learners into 10 seats, 20 duplicate enrolls, interleaved drops and enrolls with skips. |
| `EnrollmentControllerTest` | `@WebMvcTest`: every result's status code and exact JSON body. |
| `SeededApiTest` | Full context with the real seed data over HTTP. |

The concurrency tests were checked against a version with locking removed: 41 of 60 runs failed.
