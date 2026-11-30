# 0002. A single-sided, append-only journal queried in two time dimensions

- **Status:** Accepted
- **Date:** 2026-11-29

## Context
Entries arrive late and back-dated: a debit processed on one day can be worth an earlier day, and a reversal
can undo it later still. Fees are judged on a day's closing balance, so "what was Day 2's balance?" has
more than one right answer depending on when you ask. The ledger must also be append-only.

## Decision
- Every entry, held in its account's journal, records a signed amount, its **value day** (the day it
  counts for), its **processing day** (the day the ledger processed it and so learned of it) and its
  origin: the incoming event that caused it, or the overdraft fee or interest capitalization the ledger
  generated itself. An event's **original booking day** is kept on the event record; for a late event it
  is earlier than the processing day.
- There is no update or delete operation. A correction is a new entry; a reversal negates every entry of
  the event it targets. Card settlements are not reversed this way: a refund is its own event.
- One balance function answers every question: the sum of an account's entries with
  `valueDay ≤ v` and `processingDay ≤ k`. Fees, interest, availability and the report all use it.
- All entries of one event are appended together or not at all.
- The ledger is single-sided: each entry belongs to one customer account. There are no internal
  counter-accounts (fee income, card scheme, suspense).

## Consequences
- History can be replayed "as known" at any past day, which is what the report and the fee rule need.
- Restating a past day never edits anything; it adds entries.
- Without counter-accounts there's no structural proof that money is conserved, and nowhere to park money
  that moved at the card scheme but can't be matched to an authorization. Those are listed as cuts.
- Balance queries scan an account's entries. Fine at this size; snapshots per closed day are the
  first change at scale.

## Alternatives considered
- **Mutable running balance per account:** can't answer "as known on Day 5" questions and breaks append-only.
- **Double-entry with internal accounts:** conserves money by construction, but every event here touches
  exactly one customer account, so it adds structure without changing a single customer-facing number.
