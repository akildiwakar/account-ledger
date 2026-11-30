# WORKLOG

Times are UTC+4. I used Claude Code throughout. It wrote most of the code, tests and document drafts from my decisions.

## 1. Design thinking (29 Nov, from about 17:00)

- Broke the brief into rules, events and acceptance criteria, and listed the ambiguities.
- Worked out the expected results before any Java, using a small Python model that later checked the golden report.
- Reviewed public solutions to this assignment and adopted some of their policy choices after checking each against the brief. No code or text was copied.
- Chose a single-sided ledger over double-entry, rejected E6 rather than parking it in suspense, and required concurrency safety per account.

## 2. Implementation (29 Nov, from about 21:00)

- Java 21, Maven and JUnit 5, with no runtime dependencies.
- Currency-aware money in minor units, and append-only, value-dated entries.
- A light hexagonal layout with one aggregate per account.
- Authorizations, settlements, reversals, back-dated overdraft fees, and interest accrual and capitalization.
- Per-account serialization, idempotent event ids, day closes and the replay.

## 3. Testing and review (29 Nov, from about 22:30, into early 30 Nov)

- Criterion tests, a golden replay report, sensitivity runs and concurrency tests.
- Reviews found three significant defects. Each fix came with a test:
  - **Event order.** I had sorted events by booking day, but the brief says to replay them in the given order. I reversed that decision, so E10 now arrives late, on Day 6.
  - **Idempotency.** Making some rejections retryable let another event reuse an id. Ids are now permanently bound to their first content.
  - **Day close.** A close could stop part-way, and one failing account blocked the rest. Closes now plan, then commit, with failures isolated per account.
- Also abandoned: caching every rejection, and a single turnover limit that could block closes.
- Known limitation: a failed close is retried only within the 30-day window. It's documented and pinned by a test.

## 4. Documentation (late 29 Nov and the afternoon of 30 Nov)

- NUMBERS.md, AMBIGUITIES.md, REJECTED.md, the ADRs, and a four-page architecture document that covers the CBUAE consumer-protection standards.
- A Docker image for the tests and the replay.

## Final results (30 Nov, 00:49; only documents changed afterwards)

- 280 tests pass on a clean build.
- All 28 requirements trace to tests: 24 met, and 4 refused criteria tested for actual behaviour.
- The deliberately failing test fails on Days 2, 4 and 5 only.
- The replay matches the golden report byte for byte.
