# 0003. Concurrency: one writer per account, a day-close gate, idempotent event ids

- **Status:** Accepted
- **Date:** 2026-11-29

## Context
The core runs as one in-memory service that may receive concurrent requests, including several for the
same account at once. Without coordination:
- two authorizations can both see the same available balance and both be approved (double spend);
- the same authorization can be settled twice;
- an event delivered twice at once can post twice;
- an event can land while a day is being closed, so fees and interest are computed on a moving balance;
- a reader can see some, but not all, of an event's entries.

## Decision
- **One lock per account.** Validation, the decision, the append and any hold change for an account all
  happen under that account's lock, so "check available, then place the hold" is one atomic step.
  Different accounts proceed in parallel. Reads of an account take the same lock.
- **Day-close gate.** A read-write lock: events hold the read side, the end-of-day close holds the write
  side. No event straddles a close.
- **Idempotent event ids.** An event id is bound to the content it first arrived with, permanently; the
  same id with different content is a conflict. Separately, the first request claims the id for
  processing, and concurrent or later requests with the same content get the original outcome back. A
  retryable rejection releases the processing claim, never the identity (ADR 0006).
- **Why the close needs no account locks.** Locks are always taken in the same order: the day gate, then
  one account's lock. Every submit and every account query holds the gate's read side for its whole
  duration and reaches an aggregate only under that account's lock. `closeDay` holds the write side,
  which waits for all of them to finish and blocks new ones, so while the close runs no other thread can
  be inside any aggregate; taking account locks as well would add nothing. Two reads don't use the gate,
  because they are thread-safe on their own: the list of accounts (a concurrent map) and the event log
  (copied under its own monitor).
- **No command touches two accounts.** If one ever does (a transfer), locks are taken in account-id
  order so two transfers can't deadlock.

## Consequences
- Safety, not ordering: the lock guarantees no double spend and no lost update, but if two requests for
  one account arrive at the same instant, the scheduler decides which goes first. Deterministic order
  needs a per-account sequencer upstream (a partitioned log keyed by account).
- A very hot account is limited to one writer at a time.
- Closing a day pauses all writes for the duration of the close.

## Alternatives considered
- **One global lock:** simplest, but serializes unrelated accounts.
- **Optimistic retry (compare-and-set):** no blocking, but under contention on one account it retries
  repeatedly, and the retry logic is harder to reason about than a lock.
- **Actor or queue per account:** the shape a production system would take; more machinery than an
  in-memory core needs.
