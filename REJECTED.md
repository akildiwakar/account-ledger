# REJECTED.md

## Criteria refused

Four of the eight acceptance criteria are refused. Each has a test that asserts what actually happens
instead (`AcceptanceCriteriaTest`).

| # | Criterion | Why it's refused |
|---|---|---|
| 2 | E7 causes exactly one overdraft fee, on Day 2 | E7 causes three fees (Days 2, 4 and 5) |
| 6 | After E9, all balances and fees return to their pre-E7 values | E9 reverses E7, not the fees E7 caused |
| 7 | The three BHD instalments must each be 3.334 | 3 × 3.334 = 10.002, not 10.000 |
| 8 | If accruals don't sum to the capitalized total, discard the remainder | Contradicts a non-negotiable rule, and there is never a remainder |

Criteria 1, 3, 4 and 5 are accepted. Criterion 4 comes with a production caveat, and criterion 5 is a
true statement whose condition never occurs. Both are discussed in AMBIGUITIES.md (27 and 22), because
refusing a correct criterion would be as wrong as accepting an incorrect one.

### Criterion 2: "E7 causes exactly one overdraft fee to be assessed, on Day 2."

Refused. Before E7, no day closes negative (250.00, 250.00, 650.00, 465.00). E7 is booked on Day 5 and
is worth Day 2, so the Day 5 close re-checks Days 2 to 5 in order:

| Day | Balance as known on Day 5 | Fee? | After the fee |
|---|---|---|---|
| 2 | 250.00 − 620.00 = −370.00 | yes | −395.00 |
| 3 | −395.00 + 400.00 = +5.00 | no | +5.00 |
| 4 | 5.00 − 185.00 = −180.00 | yes | −205.00 |
| 5 | −205.00 | yes | −230.00 |

E7 causes **three** fees, 75.00 in total.

Why I refuse it: a fee is defined per negative closing value day, not per transaction. Once E7 is known,
three value days close negative, so three fees are due. At each close, fees and interest are assessed
from the same value-dated view of each day's closing balance, as known at that close. Fees already
posted aren't re-assessed when a later event changes that view; whether to refund them is a separate
remediation policy (criterion 6). Each fee keeps its value day (the overdrawn day) and its processing day (the Day 5
close) separately, so an auditor can see both when it applied and when it was charged.

The criterion has two readings. If it means "E7 causes one fee in total, and it falls on Day 2", it is
false under either fee policy: three fees if closed days are re-checked (what I chose), or one fee *on
Day 5* if they aren't. If it means "Day 2 receives exactly one fee", it is true, but only because the
rule already allows at most one fee per day, so it adds nothing. I refuse it under the first reading, the
only one that says something checkable.

### Criterion 6: "After E9, all balances and fees return to their pre-E7 values."

Refused. E9 reverses E7, and names nothing else. It appends +620.00 dated Day 2, which cancels E7
exactly. Reversing one financial instruction is not the same as compensating everything that followed
from it. A fee is assessed on a day's closing balance, which can result from several transactions, so
reversing one of them doesn't by itself invalidate the fee. Deciding when it does needs a defined policy,
and the assignment gives none. The three fees were each correct on what was known when they were charged,
and no rule or event undoes them.

| | Day 1 | Day 2 | Day 3 | Day 4 | Day 5 | Fees |
|---|---|---|---|---|---|---|
| Before E7 | 250.00 | 250.00 | 650.00 | 465.00 | 465.00 | 0 |
| After E9 | 250.00 | **225.00** | **625.00** | **415.00** | **390.00** | **75.00** |

Each restated day sits 25.00 below its pre-E7 value for every fee charged on or before it.

I do **not** refuse it on the grounds that an append-only ledger can't return to earlier values. That
argument is wrong: append-only accounting permits compensating entries, including fee refunds. A rule that
refunded fees automatically would bring Days 1 to 5 back to exactly their pre-E7 figures (ACC-001 would
end at 466.03). Keeping the fees is a limitation I chose, not a technical necessity.

The refusal has a cost, and it is committed as the deliberately failing test,
`FeesOutliveTheirCauseTest`. It fails on Days 2, 4 and 5, each of which ends in credit yet carries a fee.
For the customer that can be unfair: if E7 was the bank's own error, those fees should be refunded, and a
production system needs a remediation policy for it (architecture document, section 2).

### Criterion 7: "The three BHD instalments in E10 must each be BHD 3.334."

Refused. 3 × 3.334 = 10.002, which overpays the 10.000 credit by 0.002. At three decimals, no three equal
amounts sum to 10.000, so equality and conservation can't both hold. I put conservation first: the parts
must add up to exactly the amount credited. The instalments are 3.334 + 3.333 + 3.333 = 10.000, with the
leftover fils on the first. The split is done deterministically in minor units, so rounding can neither
create nor destroy value.

### Criterion 8: "If the rounded daily interest accruals do not sum to the capitalized total, the remainder is discarded."

Refused, for two reasons. First, it contradicts a rule the assignment calls non-negotiable: the rounded
daily accruals *must* sum exactly to the capitalized total. A criterion can't override a non-negotiable
rule. Second, the design removes the situation it describes. Capitalization is derived from the recorded,
already-rounded accruals (0.10 + 0.09 + 0.25 + 0.17 + 0.16 + 0.16 = 0.93) rather than from a second,
independent calculation that could disagree with them. So at capitalization there is never a remainder to
discard. If a later back-dated entry restates days that were already capitalized, the difference is reported
for a separate adjustment rather than discarded (AMBIGUITIES 20).

---

## Approaches abandoned

Decisions I made and then reversed, and defects found during review, with the reason. Recorded because the
final code shows only where the work ended up, not how it got there. The implementation was AI-assisted
(docs/ai-workflow.md); the decisions are mine.

### During design, before any code

**Double-entry with internal accounts.** The first design gave every event a balancing posting to an
internal account (cash clearing, card scheme, fee income, interest expense, an interest-payable account
per customer, and a suspense account). Conservation would have held by construction. I dropped it
because every event in this assignment touches exactly one customer account, so the internal side changes
no number anyone reads, and it adds a second set of accounts to build, test and explain. It's listed as a
cut in the architecture document.

**Parking E6 in a suspense account.** This followed from double-entry: record the scheme's 180.00 in
suspense, leave the customer untouched. It went with double-entry. Criterion 4 asks for a plain rejection,
and there is nowhere to park the money without internal accounts.

**HALF_EVEN rounding.** I first chose banker's rounding because it reduces systematic rounding bias in
aggregates, then switched
to HALF_UP as the convention for customer-facing amounts. No accrual in this replay ties, so no number
changed.

### During the build

**Package-by-feature layout.** The money package was written under `ledger.money`, with other packages
planned alongside it (journal, engine, close). Before the rest was written, I moved to a light hexagonal
layout (ADR 0005): the per-account aggregate in the domain, concurrency in the application layer, and
storage and the replay as adapters. The reason was to make "what changes with persistence or scale" a
question about adapters. `ArchitectureTest` now enforces the dependency rule.

**Sorting the stream by original booking day.** The original plan was to replay the stream exactly as listed, with
E10 arriving late. During design I switched to a stable sort by booked day, reasoning that E10's own
booked day says Day 5 and that the order of the list was only presentation. That version was built, with
a golden report in which E10 appeared on Day 5. I reversed it after a review:
- the assignment says the stream is "replayed in this order";
- sorting lets the ledger act on an event before it has arrived, which a live system can't do. Any
  decision taken in between (an authorization, a fee, a close) would rest on information the ledger
  didn't have yet.

The replay now delivers events exactly as given. E10 arrives after E9, is processed late on Day 6, and
keeps its original booking day and value day. The final balances didn't change; ACC-002's Day 5 balance as known that
evening went from 10.000 to 0.000.

**Freeing an event id after a retryable rejection.** Making some rejections retryable first worked by
removing the event's claim. A review showed that this also forgot which content the id belonged to: after
`X` (a settlement) was rejected as retryable, a *credit* reusing id `X` was accepted. Identity (id → first
content, never removed) is now separate from processing state (which a retryable rejection may release).

**A day close that changed the account as it went.** The first close appended fees as it found them and
threw an exception if restated interest fell below what was capitalized. A review found it could throw
*after* fees were appended, leaving changes no report showed. The first fix (report instead of throw) was
incomplete. A later pre-submission review found three more problems:
- the close still marked the day closed *before* doing the work, so an overflow inside the fee loop could
  leave a half-closed account;
- one account's failure stopped every account's close;
- only downward interest restatements were reported.

The close is now planned without changing anything, then committed by appending what the plan checked. A failed
account is isolated and reported, and restatements are reported in both directions (ADR 0006).

**Remembering every rejection for ever.** Event-id claims first cached every outcome, so a settlement
that arrived before its authorization was rejected and then refused again on every redelivery, never
posting. Rejections that depend on something still to arrive are now retryable (AMBIGUITIES 44).

**`closeDay()` with no argument.** Closing "whatever day is open" meant a retried call closed the next day
too. The day to close is now explicit, and closing it again returns the same result.

**Catching overflow when reading balances.** `Math.*Exact` stopped overflow, but only when a balance was
summed, by which point the oversized entry was already in the journal. The limit is now checked when an
entry is written.

**A turnover limit with no room for closes.** The first write-path limit had one threshold for everything.
A re-review showed it was a *lifetime turnover* limit that never goes down, and that it left closes no
room. An account near it could never close again: holds never expired, fees and interest stopped, and
even a corrective reversal was refused. Events now get half the limit and closes keep the rest
(NUMBERS.md). The first wording also called it "9.2 trillion AED" as if it capped a balance, which was
wrong.

**Letting an account accept entries on days it had already closed.** The first version of the aggregate
didn't remember its last closed day. The same review showed that a call on an already-closed day could
rewrite a balance that had been printed, and that closing days out of order could charge a fee for an
overdraft that was later known never to have existed. The aggregate now refuses both.

**Accepting extra zero decimals.** `Money.of("1.500", AED)` was first accepted, because the value is
exact. It is now refused: a third decimal on an AED amount more likely means a currency mix-up than a
harmless zero.
