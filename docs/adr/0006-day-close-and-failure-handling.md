# 0006. Day close: plan, then commit; failures isolated; rejections classified

- **Status:** Accepted
- **Date:** 2026-11-29

## Context
A pre-submission review found failure paths that the six-day replay never exercises, but a reviewer
would:
- a close that failed part-way left an account half-closed, with fees posted that no report showed;
- one account's failure stopped the whole ledger's close;
- `closeDay()` had no day argument, so a retried call closed the next day too;
- every rejection was remembered for ever, so a settlement that arrived before its authorization could
  never post.

## Decision
- **Plan, then commit.** `AccountLedger.planClose` works out the fees, expiries, accrual adjustments,
  capitalization and alerts without changing the account. `commit` applies the plan using only list
  appends and map replacements of values the plan already checked, and marks the day closed last. Every change to an
  account bumps a version number. A plan whose version no longer matches is refused before anything is
  applied.
- **Failures are isolated.** If an account's plan fails, the service leaves it untouched, reports it as
  `CLOSE_FAILED`, closes the other accounts and advances the day. Later closes retry it, re-checking every
  value day still inside the 30-day window, and capitalization happens at the first successful close on
  or after its day.
- **Closing is idempotent by day.** `closeDay(day)` closes the open day; for a day already closed, it
  returns the stored result; for a later day, it refuses.
- **Rejections are retryable or final.** `ReasonCode.retryable()` marks rejections that depend on
  something still to arrive. Their processing claim is released, so a redelivery is evaluated again.
  The event id stays tied to its first content for good, so it can't be reused for something else. Final
  rejections are remembered, and a redelivery returns them as a duplicate.
- **Limits on the write path.** Each account has a lifetime turnover limit. Events may use half of it,
  and the other half is reserved for closes. An event past its half is refused before it is written, so no
  later read can overflow, and closes have a reserve of their own for fees and interest. The reserve is
  finite; if it runs out, that account's closes fail and are reported.

## Consequences
- A close whose plan fails changes nothing, and no other thread ever sees a close half-applied (it runs
  under the gate's write side). Every outcome is reported.
- **What this does not guarantee: crash safety.** State is in memory only. A process crash loses
  everything, and a JVM error (such as running out of memory) part-way through a commit could leave an
  account partly updated. "All or nothing" here means *with respect to validation failures and concurrent
  readers*. Durability needs a persistent log written before acknowledging (architecture document, §4).
- An account whose close fails is left as it was and reported every day until a close succeeds; it
  doesn't stop the others. The remaining causes are a defect or an account whose close reserve of turnover
  has run out. Production would also suspend an account after repeated failures (architecture document).
- **Known limitation: recovery only reaches back 30 days.** The 30-day window moves with each close. If a
  failure persists until a value day leaves the window, that day's fees and interest are never assessed.
  A Day 1 fee unresolved when Day 31's close fails is lost when Day 32's close succeeds, and a test pins
  this. There is no recovery subsystem. Production needs the unresolved close work tracked per account,
  or an operator to intervene, before affected days leave the window.
- The close does its work twice over in memory (plan, then apply). That's negligible next to the scans
  it already performs (ADR 0002).

## Alternatives considered
- **Stop the whole ledger when any account fails:** simplest and safest for the books, but one bad account
  becomes a ledger-wide outage.
- **Plan every account, then commit all together:** atomic across accounts, but nothing requires that,
  because no rule spans two accounts.
