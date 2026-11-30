# AMBIGUITIES.md

Every place where the assignment can be read more than one way, how I read it, and what the other reading
would have produced. Where a choice moves a number, the number is given. The code implements one policy,
so the alternative finals were computed with a separate model of the rules, outside the Java code
(AI-assisted), and are stated as derivations, not test results.

The four decisions that move ACC-001's final balance:

| Decision | Chosen | ACC-001 final | Other reading | ACC-001 final |
|---|---|---|---|---|
| Do back-dated entries reopen closed days for fees? | Yes | **390.93** | No: closed days are sealed | 441.01 |
| Do fees come back when E9 reverses E7? | No | **390.93** | Yes: refund automatically | 466.03 |
| What happens to E6 (no matching authorization)? | Rejected | **390.93** | Force-posted to the customer | 210.69 |
| Is interest computed on restated balances? | Yes | **390.93** | No: on each day as known then | 390.81 |

---

## Time and ordering

**1. Which day is an event's "Day"?** *Resolution:* three days, with one name each, used the same way
everywhere:
- **original booking day:** the day the event says it was booked (the listed Day; `LedgerEvent.bookedOn`);
- **value day:** the day the money counts for;
- **processing day:** the open business day on which the ledger processed the event and recorded its
  entries, i.e. the day the ledger *learned* of it (`EventResult.processedOn`, `Entry.processingDay`).

For an event that arrives on time, the original booking day and the processing day are the same. For a
late one (E10) they differ. Every balance is asked for at a value day *as known on* a processing day.

**2. E10 is listed after E9 (Day 6) but is booked on Day 5.** The assignment says the stream is
"replayed in this order". *Resolution:* events are processed exactly as listed, as if they arrived in real
time. E10 arrives after E9, when Day 5 has already closed, so it's a late arrival. It's processed on Day 6,
keeps its original booking day (Day 5) and value day (Day 5), and is flagged late. Its entries are recorded as
learned on its processing day, Day 6. ACC-002's Day 5 balance as known that evening is 0.000; restated, it's 10.000. Day 5's
interest is picked up by the Day 6 close, so the final balance is 10.008. *Other reading (sort by original
booking day):* E10 applied on Day 5. The final numbers are the same, but the ledger would act on an event before
it arrived (REJECTED.md).

**3. What does each day's "closing ledger balance" mean when later events change earlier days?**
*Resolution:* the per-day section prints the balance as known at that day's close, which is what was
true when the day ended. A final table prints every day again, restated with everything known at the end,
so you can see what E7 and E9 changed (Day 2: 250.00 as known then, 225.00 restated).

**4. Can an event be processed on a day that has already closed?** *Resolution:* no. A closed day's printed
figures are final. An event that arrives late is processed on the open day (its processing day), keeps
its original booking day and value day, and is flagged as late. Back-dating is expressed through the value
day, never by reopening a closed day.

**5. Can a value day be later than the processing day?** None are in the stream. *Resolution:* rejected
(`FORWARD_VALUE_DATE`). Scheduled payments are out of scope.

**6. How far back can a value date go?** Unbounded in the assignment. *Resolution:* 30 days; older
needs approval (`BACK_VALUE_REQUIRES_APPROVAL`). See NUMBERS.md.

## Overdraft fees

**7. Does a back-dated entry reopen already-closed days for fee assessment?** The fee rule is defined on
"all entries with value_date ≤ that day", and E7 changes exactly that, for Day 2, after Day 2 closed.
*Resolution:* yes. Each close re-checks every open value day, earliest first, against what is known
now. *Other reading (sealed days):* only Day 5 is checked on Day 5, so one fee, dated Day 5; interest
1.01; ACC-001 ends at **441.01**.

**8. "Booked with value_date equal to the day assessed": the day judged, or the day the check ran?**
*Resolution:* the day judged (the overdrawn day). E7's Day 2 overdraft is charged with value day Day 2,
recorded by the Day 5 close (processing day Day 5). That keeps the charge in the period that caused it, and criterion 2 ("a fee on Day 2")
assumes it. *Other reading:* all three fees dated Day 5. Still three fees, but Days 2 to 4 would restate
higher, and ACC-001 would end at 390.97 (interest 0.97).

**9. Is a balance of exactly zero overdrawn?** *Resolution:* no. The rule says "negative", so 0.00 is
not charged and −0.01 is. This is why a fee of 30.00 still charges three days (NUMBERS.md).

**10. Can fees cascade?** *Resolution:* yes, and in a fixed order. Days are judged earliest first, and a
fee lowers its own day and every later day before those are judged. On Day 5: Day 2 −370.00, fee,
−395.00; Day 3 +5.00, no fee; Day 4 −180.00, fee, −205.00; Day 5 −205.00, fee, −230.00. A second pass
finds nothing new, because a fee can only affect its own day and later ones.

**11. Do holds count toward the fee balance?** *Resolution:* no. The rule names the closing *ledger*
balance. Holds reduce available balance only.

**12. ACC-002 is in BHD and the fee is in AED. What if it were overdrawn?** It never is here.
*Resolution:* no fee is charged (no schedule exists for BHD, and converting would invent an FX rate), and
the day's errors print `FEE_SCHEDULE_MISSING`. It's never skipped silently. **(tested)**

**13. When E9 reverses E7, do E7's fees go too?** *Resolution:* no. E9 names E7 and nothing else, and no
rule refunds a fee. The fees stay, and the deliberately failing test records the cost. See REJECTED.md,
criterion 6. *Other reading:* refund automatically: zero fees, interest 1.03, ACC-001 ends at
**466.03**.

## Interest

**14. Is each day's accrual computed on its balance as known then, or as finally known?** *Resolution:*
as finally known (restated). At each close, every open day's accrual is recomputed, and any difference
from what was recorded is appended as an adjustment record. Nothing is edited. By the end of Day 6, the
accruals per day are 0.10, 0.09, 0.25, 0.17, 0.16, 0.16 = **0.93**. *Other reading (as known):* Day 5
earns nothing because at its close it was −230.00, even though it finally closes at +390.00. Interest
0.81, ACC-001 ends at **390.81**.

**15. Round each day, or round a running total?** *Resolution:* round each day's accrual once. Each
day's amount then depends only on that day's balance, so restating one day adjusts only that day.
*Other reading:* rounding the running total gives 0.92. Both "sum exactly".

**16. Which rounding mode?** Not stated. *Resolution:* HALF_UP. No balance in this replay lands on a
tie, so it changes nothing here; at half the rate it would (NUMBERS.md).

**17. Does Day 6 accrue on its balance before or after the capitalization credit?** *Resolution:*
before. The capitalization is credited after the day's accrual, so it's left out of that day's interest
base; otherwise the amount would depend on itself.

**18. Do fees reduce the interest base?** *Resolution:* yes. Interest is on the closing ledger balance,
and fees are ledger entries. Restated Day 2 is 225.00 (250.00 minus its fee), which earns 0.09, not 0.10.

**19. Is there interest on negative balances?** *Resolution:* no. "Positive balances only", so
negative and zero days accrue nothing. There is no debit interest.

**20. What if a balance is restated after interest has been capitalized?** It can't happen in the
window. *Resolution:* the close raises `INTEREST_RESTATED_AFTER_CAPITALIZATION` with the signed amount,
in either direction: the customer is owed more, or more was capitalized than is now supported. It's
reported when it appears or changes, *including when it goes back to zero* ("cleared"), so an earlier
alert isn't acted on after it stopped being true. Nothing is posted automatically: like a fee refund,
correcting interest already paid out is a deliberate act, not a side effect. The adjustment itself sits
outside this model, so the alert is informational. Its figure is always the full difference from what was
capitalized, and a correction made by hand doesn't reduce it. **(tested: upward, downward and cleared)**

## Authorizations and settlements

**21. What is "available balance"?** *Resolution:* the ledger balance as known today (value day and
processing day on or before today) minus active holds. E8 sees −155.00 (E7 was processed earlier that day), so a 90.00
hold would leave −245.00: declined.

**22. Criterion 5 is about Auth-B, but Auth-B is declined.** The rule it states is right, but its "if"
never comes true. It may be a test of whether a true statement gets refused, or a slip for Auth-A.
*Resolution:* accepted. The rule is implemented and shown on Auth-A: on Day 2 the ledger balance stays
250.00 while available drops to 50.00.

**23. "Auth-B is never settled inside the window."** Since Auth-B is declined, it has no hold to settle.
*Resolution:* nothing to do. Even an approved Auth-B would not reach the 7-day expiry by Day 6.

**24. Auth-A was approved on Day 2 against 250.00 available, leaving 50.00 after its 200.00 hold. By Day 5,
Day 2 is known to have been −370.00. Is the approval revisited?** *Resolution:* no. An approval is a
decision made on what was known at that moment, and the ledger can still show exactly what that was
(Day 2 as known on Day 2). That back-dated entries can make it look wrong in hindsight is a real credit risk,
discussed in the architecture document.

**25. A settlement smaller than its hold.** E5 settles 185.00 against 200.00. *Resolution:* post 185.00
and release the other 15.00 (one capture per authorization).

**26. A settlement larger than its hold.** Not in the stream. *Resolution:* rejected
(`OVER_SETTLEMENT`); the approval only covered the hold. See NUMBERS.md.

**27. E6 settles Auth-Z, which doesn't exist.** *Resolution:* rejected (`UNKNOWN_AUTHORIZATION`),
nothing posted, as criterion 4 says. *Caveat:* what production should do depends on whether external
clearing has already happened and on the applicable card scheme's rules. If the scheme has already moved
the money (for example a force post), rejecting it creates a reconciliation break rather than a saving,
and the item needs an internal suspense account and an operations queue. If it hasn't, refusing or
disputing it may be correct. *Other
reading (force post):* still three fees, interest 0.69, ACC-001 ends at **210.69**.

**28. Is a settlement checked against available balance?** *Resolution:* no. The hold already reserved
the money; the settlement only has to fit within it.

**29. Is a debit checked against available balance?** *Resolution:* no. The rule gates authorizations
only. That's what lets E7 overdraw the account, which the fee rule exists for.

**30. Can an authorization id be reused after a decline?** *Resolution:* no. Authorization ids are
unique for ever, so a later settlement can't be matched to the wrong one.

## Reversals

**31. What exactly does a reversal undo?** *Resolution:* every entry the target event posted, negated,
on the target's value date. E10's three instalments would be reversed as three entries in one step.
Fees and interest caused by the target are not touched (see 13).

**32. What value date should a reversal carry?** *Resolution:* the target's. E9 is dated Day 2, like E7.
A reversal with a different value date is rejected (`REVERSAL_VALUE_DATE_MISMATCH`) rather than quietly
corrected.

**33. Reversing a reversal, or reversing twice?** *Resolution:* both rejected. To redo E7, post a new
event.

## Instalments

**34. "Three equal instalments" of BHD 10.000.** At three decimals, three equal parts can't add up to
10.000. *Resolution:* 3.334 + 3.333 + 3.333, with the leftover fils on the first part. Criterion 7 is
refused (REJECTED.md).

**35. One event or three?** *Resolution:* one event that posts three entries together. If it's refused,
none are posted, and no other thread can see some of them without the rest. It is idempotent and
reversible as a single unit. (In memory only: none of this survives a crash.)

## Wording of the criteria

**36. Criterion 1: "evaluated at end of Day 5 and before any fee is assessed."** *Resolution:* after
Day 5's events (so E7 is known) and before Day 5's close (when fees are assessed): Day 2 = 250.00 − 620.00
= −370.00. Accepted.

**37. Criterion 2 can be read two ways.** "E7 causes one fee in total, on Day 2" is false under either
fee policy (three fees with retroactive assessment; one fee on Day 5 with sealed days). "Day 2 gets
exactly one fee" is true, but only because the rule already allows one fee per day. Refused under the
first reading, the only one that says anything (REJECTED.md).

## Accounting model and output

**38. Single-sided or double-entry?** Not stated. *Resolution:* single-sided. Every entry belongs to one
customer account. Double-entry is listed as a cut in the architecture document.

**39. Is a declined authorization an error?** *Resolution:* no. A decline is the rules working. The
errors section lists rejected events (invalid instructions) and close-time problems only.

**40. What do "authorization states" show for a day?** *Resolution:* every authorization on the account
as it stood at that day's close: active with its hold, settled with the amount, declined, expired or
voided.

## Concurrency

**41. The same event delivered twice.** *Resolution:* the second delivery returns the first one's outcome
marked as a duplicate and changes nothing. An event id is tied to the content it first arrived with, for
good. The same id with different content is always rejected, even after a retryable rejection of the
original. **(tested, sequential and concurrent)**

**42. Two requests for one account at the same instant.** *Resolution:* they are serialized by the
account's lock, so neither sees a half-applied state. *Which* goes first is up to the scheduler. A fixed
order needs a sequencer in front of the ledger (architecture document).

**43. An event whose original booking day isn't open yet.** *Resolution:* rejected
(`BOOKED_DAY_IN_THE_FUTURE`) as retryable. The outcome isn't cached, so the same event can be delivered
again once that day opens. Its event id stays bound to its original content for good (item 41).

## Operations and limits

**44. A settlement arrives before its authorization.** Card networks don't guarantee order. *Resolution:*
it's rejected (`UNKNOWN_AUTHORIZATION`), but the rejection is *retryable*: the outcome isn't cached, so a
redelivery of the same event after the authorization arrives is evaluated again and posts. The event id
itself stays bound to its original content for good, so different content under that id is still
rejected (item 41). The same holds for an unknown account, an unknown reversal target, and a day not yet
open. Every other rejection is final, and a redelivery returns it unchanged. **(tested)**

**45. Can a card settlement be reversed with a plain reversal?** *Resolution:* no
(`CANNOT_REVERSE_A_SETTLEMENT`). A refund or chargeback has its own lifecycle, linked to the
authorization; a plain reversal would leave the authorization showing as settled for money returned.

**46. What if one account's close fails?** *Resolution:* the close is planned first without changing the
account, then committed by appending what the plan already checked. If an account's plan fails, that account is left
exactly as it was and reported (`CLOSE_FAILED`). The other accounts still close and the day still
advances. Later closes retry it, re-checking every value day still inside the 30-day window.
*Known limitation:* if the failure persists until a day leaves that window, that day's fees and interest
are never assessed. For example, a Day 1 fee still unresolved when Day 31's close fails is lost when Day
32's close succeeds, because Day 32's window starts at Day 2. A test pins this behaviour. Production needs
the unresolved close work tracked, or an operator to intervene, before affected days leave the window.
**(tested)**

**47. What if the same day is closed twice?** *Resolution:* the second call returns the first result and
changes nothing. Closing a day that isn't open yet is refused. **(tested)**

**48. What if the capitalization day's close is missed?** *Resolution:* interest is capitalized at the
first close on or after that day. **(tested)**

**49. How large can amounts get?** *Resolution:* each account has a **lifetime turnover** limit: the sum
of the absolute values of every entry it has ever had. It's not a balance limit, and it never goes down.
Events may use half of it (`AMOUNT_LIMIT_EXCEEDED` beyond that). The other half is reserved for closes, so
closes keep working after events are refused, *until that reserve runs out*. Then that account's closes
fail and are reported (`CLOSE_FAILED`). The bound keeps journal balance sums within a `long`, and leaves
room to multiply a balance by any rate up to 10,000 bp. It doesn't guarantee that every calculation is
free of overflow: rates above 10,000 bp, and accumulated accrual sums, aren't covered by it. See
NUMBERS.md. **(tested, including the reserve running out)**

**50. How many instalments can a credit have?** *Resolution:* 1 to 100 (`INVALID_INSTALMENTS`). See
NUMBERS.md. **(tested)**
