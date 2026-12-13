```markdown
# AI Prompt & Use Record

Tool: Claude Code (VS Code extension), model: Claude Opus 5.5 (claude-opus-5-5). Dates: 2026-12-13 – <fill in>.

## How I used AI
<2–4 sentences, written yourself at the end: what AI generated, what you decided, how you verified.>

## Summary
| # | Activity | Decision | Verified by |
|---|----------|----------|-------------|
| AI-01 | Requirement analysis | EDITED — gaps folded into CLAUDE.md; 4 open choices decided by me | Read review against brief; re-read updated CLAUDE.md |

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
```