# Specification

What the ledger must do, with IDs that tests reference (`// SPEC: R4` or in `@DisplayName`).
`R` = given by the assignment, `C` = the assignment's acceptance criteria, `X` = requirements I added
to make the core production-shaped. Interpretations are argued in `AMBIGUITIES.md`; refusals in
`REJECTED.md`; constants in `NUMBERS.md`.

## Scope

In: an in-memory ledger core, exercised by a test suite and a replay command.
Out: web layer, persistence, UI, database, FX, multiple fee schedules, statements.

## Given requirements

| ID | Requirement |
|---|---|
| R1 | Two accounts: `ACC-001` in AED opening at 0.00, `ACC-002` in BHD opening at 0.000. |
| R2 | AED has 2 decimal places, BHD has 3. Amounts are stored and rounded at their own currency's precision. |
| R3 | The ledger is append-only: no event record is ever changed or deleted. |
| R4 | Overdraft fee of AED 25.00, at most once per day per account, when that day's closing ledger balance (all entries with value date on or before that day) is negative. The fee's value date is the day assessed. |
| R5 | Daily interest of 0.04% on the closing ledger balance, positive balances only. The accruals are capitalized as a single credit at the end of Day 6, and the rounded daily accruals sum exactly to the capitalized amount. |
| R6 | An authorization is approved only if available balance (ledger balance minus active holds) is still at or above zero after its hold is applied. |
| R7 | The event stream below is replayed, and for each of Days 1 to 6 the output shows the closing ledger balance, fees assessed, authorization states and errors. |
| R8 | A runnable test suite or script drives the replay. |

## Event stream

| Event | Original booking day | Type | Account | Details | Value day |
|---|---|---|---|---|---|
| E1 | Day 1 | Credit | ACC-001 | AED 1,200.00 | Day 1 |
| E2 | Day 1 | Debit | ACC-001 | AED 950.00 | Day 1 |
| E3 | Day 2 | Authorization | ACC-001 | Auth-A, hold AED 200.00 | Day 2 |
| E4 | Day 3 | Credit | ACC-001 | AED 400.00 | Day 3 |
| E5 | Day 4 | Settlement | ACC-001 | Auth-A settles for AED 185.00 | Day 4 |
| E6 | Day 4 | Settlement | ACC-001 | Auth-Z settles for AED 180.00 (no Auth-Z authorization exists) | Day 4 |
| E7 | Day 5 | Debit | ACC-001 | AED 620.00 | Day 2 |
| E8 | Day 5 | Authorization | ACC-001 | Auth-B, hold AED 90.00 | Day 5 |
| E9 | Day 6 | Reversal | ACC-001 | Reverses E7 | Day 2 |
| E10 | Day 5 | Credit | ACC-002 | BHD 10.000 in three equal instalments | Day 5 |

The stream is processed exactly in this order, as if events arrived in real time. E10 is listed after E9,
so it arrives after Day 5 has closed: its processing day is Day 6, and it keeps its original booking day
(Day 5) and value day (Day 5) (`AMBIGUITIES.md` 1, 2). Auth-B is never settled inside the window.

## Acceptance criteria and verdicts

| ID | Criterion (as given) | Verdict |
|---|---|---|
| C1 | The Day 2 closing ledger balance, evaluated at end of Day 5 and before any fee is assessed, is AED −370.00. | Accepted |
| C2 | E7 causes exactly one overdraft fee to be assessed, on Day 2. | **Refused** |
| C3 | The Day 4 settlement of Auth-A must be accepted. | Accepted |
| C4 | Any settlement referencing an authorization ID not present in the ledger must be rejected and the funds must not leave the account. | Accepted, with a production caveat |
| C5 | If Auth-B is approved, its hold reduces available balance but not ledger balance. | Accepted (Auth-B is declined; the rule is shown on Auth-A) |
| C6 | After E9, all balances and fees return to their pre-E7 values. | **Refused** |
| C7 | The three BHD instalments in E10 must each be BHD 3.334. | **Refused** |
| C8 | If the rounded daily interest accruals do not sum to the capitalized total, the remainder is discarded. | **Refused** |

A refused criterion is tested by asserting the correct behaviour instead.

## Added requirements

| ID | Requirement |
|---|---|
| X1 | **Concurrency.** Concurrent requests for the same account never approve holds beyond available balance, never post an event twice and never settle an authorization twice. |
| X2 | **Idempotency.** An event id seen before with the same payload returns the original outcome and changes nothing, when that outcome was final (posted, or a final rejection). A retryable rejection (X12) isn't cached, so a redelivery of the same payload is evaluated again. The same id with a different payload is rejected as a conflict, including after a retryable rejection. |
| X3 | **No silent failures.** Every rejected event has a reason code and appears in that day's errors. An overdrawn account with no fee schedule for its currency produces a `FEE_SCHEDULE_MISSING` error. |
| X4 | **All or nothing.** An event's entries are all recorded or none are. |
| X5 | **Determinism.** The same input produces a byte-identical report. |
| X6 | **Late arrival.** An event whose original booking day is earlier than the ledger's open day is processed on the open day (its processing day), keeps its original booking day and value day, and is flagged late. |
| X7 | **Back-value limit.** A value date more than 30 days before the open day is rejected as needing approval. |
| X8 | **Settlement.** Settling below the hold posts the settled amount and releases the rest. Settling above the hold, or against an unknown, declined, expired or already-settled authorization, is rejected with a distinct reason code. |
| X9 | **Reversal.** A reversal negates every entry of its target event with the same value day. Reversing an unknown event, an already-reversed event, a reversal or a card settlement (a refund is its own event), or using a different value day, is rejected. |
| X10 | **Authorization lifecycle.** An authorization ends as declined, settled, expired (after 7 days) or voided; expiry and void release the hold. Only an active authorization can be settled or voided. |
| X11 | **Safe day close.** A close whose plan fails changes nothing, and no other thread sees a close half-applied. An account whose close fails is reported and the others still close. Closing the same day twice changes nothing. (In memory only: not crash-durable. A failed close is retried only while its value days are inside the 30-day window; see AMBIGUITIES 46.) |
| X12 | **Retryable rejections.** A rejection that depends on something still to arrive (the account, the authorization, the reversal target, or the event's original booking day being open) is not remembered, so a redelivery of the same content is evaluated again. The event id stays bound to its first content. |

## Expected results

| Item | Value |
|---|---|
| Overdraft fees on ACC-001 | 3 × AED 25.00, value dates Day 2, Day 4, Day 5 |
| Interest capitalized, ACC-001 | AED 0.93 (0.10 + 0.09 + 0.25 + 0.17 + 0.16 + 0.16) |
| ACC-001 closing balance, Day 6 | **AED 390.93** |
| Auth-A | Approved on Day 2 (available 50.00); settled for 185.00 on Day 4, remaining 15.00 released |
| Auth-B | Declined on Day 5 (available would be −245.00) |
| E6 | Rejected: unknown authorization; nothing posted |
| E10 | Arrives after E9: original booking day 5, value day 5, processing day 6 (late); BHD 3.334 + 3.333 + 3.333 = 10.000 |
| Interest capitalized, ACC-002 | BHD 0.008 |
| ACC-002 closing balance, Day 6 | **BHD 10.008** |

## Deliverables

- [x] `README.md`: how to run the suite and read the output
- [x] `NUMBERS.md`: every constant, why that value and not half of it
- [x] `AMBIGUITIES.md`: every ambiguity and its resolution
- [x] `REJECTED.md`: refused criteria with reasons, plus approaches abandoned mid-build
- [x] One failing test against my own design, annotated inline with what it reveals
  (`src/test/java/ledger/knownfailure/FeesOutliveTheirCauseTest.java`, run with `./mvnw test -Pknown-failure`)
- [x] `WORKLOG.md`: timestamped, prepared by the maintainer with AI assistance
- [x] Architecture and trade-offs document (PDF, 2–4 pages): `docs/architecture.pdf`
