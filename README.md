# course-waitlist

A small Spring Boot service that handles **enroll**, **drop** and **FIFO waitlist promotion** for one
course offering. A learner may enroll only if they have completed all of the offering's prerequisites.
When the offering is full, eligible learners join a first-in-first-out waitlist. When an enrolled
learner drops, the earliest *still-eligible* learner on the waitlist takes the seat; learners who have
become ineligible while waiting are skipped and removed. Every operation on an offering runs under one
per-offering lock, so the rules hold under concurrent requests. State is kept in memory.

## How this was built

The implementation was generated with [Claude Code](https://claude.com/claude-code) under my
direction. The design decisions, reviews and verification are mine: I set the requirements and
assumptions, chose between the options the AI raised, decided which code-review findings to fix, and
reviewed and committed each stage myself. Every prompt, what it produced, what I accepted or changed,
and how it was verified is recorded in [AI-USAGE.md](AI-USAGE.md).

## Assumptions (summary)

Full list with rationale and rejected alternatives: [DESIGN.md §2](DESIGN.md#2-assumptions).

- **Eligible** means the learner has completed *all* of the offering's prerequisites.
- Eligibility is checked on enroll **and checked again at promotion**, because it can change while a
  learner waits.
- An ineligible learner who tries to enroll is rejected (`PREREQUISITE_NOT_MET`), never waitlisted.
- An ineligible learner who reaches the head of the waitlist when a seat opens is **skipped and
  removed**; promotion moves on to the next learner. At most one learner is seated per drop.
- A duplicate enroll is idempotent (`ALREADY_ENROLLED` / `ALREADY_WAITLISTED`, no change). A repeated
  drop is a client error (`NOT_ENROLLED`, 409).
- Dropping while waitlisted just leaves the queue; nobody is promoted.
- Re-enrolling after a drop or a skip is a new request, at the back of the queue.
- The waitlist is unbounded. `position` is 1-based and shows the learner's current place.
- Capacity is fixed. Ids match exactly (case-sensitive, not trimmed). No auth. In memory, single JVM.

## Prerequisites

- **JDK 21.**
- Nothing else: the Maven wrapper (`./mvnw`) is included and downloads Maven on first use.

## Commands

Run from the project root.

| What | Command |
|---|---|
| All tests | `./mvnw test` |
| Concurrency tests only | `./mvnw test -Dtest='*ConcurrencyTest'` |
| Run the app (port 8080) | `./mvnw spring-boot:run` |

On Windows, use `mvnw.cmd` instead of `./mvnw`.

## Seed data

Loaded at startup by `SeedDataConfig` and reset on every restart.

**Offering**

| Offering | Capacity | Prerequisites |
|---|---|---|
| `CS201` | 2 | `CS101` |

**Learners**

| Learner | Completed courses | Eligible for CS201 |
|---|---|---|
| `L1` | `CS101` | Yes |
| `L2` | `CS101` | Yes |
| `L3` | `CS101` | Yes |
| `L4` | `CS101` | Yes |
| `L5` | — | No |
| `L6` | `CS101` | Yes |

## API examples

Start the app with `./mvnw spring-boot:run`, then run these in order against the fresh seed data. Each
command prints the JSON body followed by the HTTP status code. The full endpoint and status table is in
[DESIGN.md §7](DESIGN.md#7-api).

```bash
# 1. Read the offering
curl -s -w ' %{http_code}\n' http://localhost:8080/offerings/CS201
```
```
{"outcome":"OFFERING","offeringId":"CS201","capacity":2,"enrolled":[],"waitlist":[]} 200
```

```bash
# 2. L1 and L2 take the two seats
curl -s -w ' %{http_code}\n' -X POST http://localhost:8080/offerings/CS201/enrollments \
  -H 'Content-Type: application/json' -d '{"learnerId":"L1"}'
curl -s -w ' %{http_code}\n' -X POST http://localhost:8080/offerings/CS201/enrollments \
  -H 'Content-Type: application/json' -d '{"learnerId":"L2"}'
```
```
{"outcome":"ENROLLED"} 201
{"outcome":"ENROLLED"} 201
```

```bash
# 3. The offering is full, so L3 is waitlisted
curl -s -w ' %{http_code}\n' -X POST http://localhost:8080/offerings/CS201/enrollments \
  -H 'Content-Type: application/json' -d '{"learnerId":"L3"}'
```
```
{"outcome":"WAITLISTED","position":1} 202
```

```bash
# 4. L5 lacks CS101, so the request is rejected
curl -s -w ' %{http_code}\n' -X POST http://localhost:8080/offerings/CS201/enrollments \
  -H 'Content-Type: application/json' -d '{"learnerId":"L5"}'
```
```
{"outcome":"PREREQUISITE_NOT_MET","missing":["CS101"]} 422
```

```bash
# 5. A duplicate enroll changes nothing
curl -s -w ' %{http_code}\n' -X POST http://localhost:8080/offerings/CS201/enrollments \
  -H 'Content-Type: application/json' -d '{"learnerId":"L1"}'
```
```
{"outcome":"ALREADY_ENROLLED"} 200
```

```bash
# 6. L1 drops, so L3 is promoted from the waitlist
curl -s -w ' %{http_code}\n' -X DELETE http://localhost:8080/offerings/CS201/enrollments/L1
```
```
{"outcome":"DROPPED","promoted":"L3","skipped":[]} 200
```

```bash
# 7. Dropping L1 again is a conflict
curl -s -w ' %{http_code}\n' -X DELETE http://localhost:8080/offerings/CS201/enrollments/L1
```
```
{"outcome":"NOT_ENROLLED"} 409
```

```bash
# 8. Read the offering again
curl -s -w ' %{http_code}\n' http://localhost:8080/offerings/CS201
```
```
{"outcome":"OFFERING","offeringId":"CS201","capacity":2,"enrolled":["L2","L3"],"waitlist":[]} 200
```

## Documentation

- [DESIGN.md](DESIGN.md): scope, assumptions, domain model, invariants, promotion rules, concurrency,
  API, tradeoffs and testing.
- [LIMITATIONS.md](LIMITATIONS.md): limits and follow-up risks within scope, including deferred
  code-review findings.
- [AI-USAGE.md](AI-USAGE.md): every AI prompt, what it produced, and what I decided and verified.
