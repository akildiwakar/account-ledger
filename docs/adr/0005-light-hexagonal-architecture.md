# 0005. A light hexagonal architecture with the account as the aggregate

- **Status:** Accepted
- **Date:** 2026-11-29

## Context
The core is in-memory today, but the questions that matter for it are about what changes later:
persistence, more volume, more ways of receiving events. The ledger rules should not have to change
when any of those do. At the same time this is a small codebase, and every interface is something a
reader has to understand.

## Decision
Three layers, each depending only on the ones inside it:

- **Domain** (`ledger.domain`): money, business days, and the per-account aggregate
  (`AccountLedger`) that holds the account's entries, holds, fees charged and interest accruals and
  enforces the rules. Pure code: no I/O, no locks, no knowledge of how it's stored or called.
- **Application** (`ledger.application`): the use cases (submit an event, close a day, query).
  It owns concurrency (one lock per account, the day-close gate, idempotent event ids) and turns
  domain results into outcomes.
- **Adapters** (`ledger.adapter`): the in-memory account repository, and the replay command with its
  report printer.

Two ports, both with a reason to exist:

- **Inbound `Ledger`**: the API that the replay and the tests drive.
- **Outbound `AccountRepository`**: where aggregates live. In memory now. The port keeps storage out
  of the domain logic, so a persistent store wouldn't change the rules. Production persistence would
  also need transaction boundaries, durable idempotency (event identities and outcomes) and recovery
  after a crash, which a repository adapter alone doesn't provide.

For event processing, the account is the aggregate **and** the unit of locking: one writer per
account means the consistency boundary and the concurrency boundary are the same thing. A day close is
the exception: it takes the day gate's write side, which excludes every submit and query on every
account while it runs, and then closes the accounts one after another.

`ArchitectureTest` fails the build if the domain imports the application or an adapter, if the
application imports an adapter, or if the domain uses I/O or concurrency primitives.

## Consequences
- Domain rules are tested without locks, threads or storage.
- Persistence has a concrete seam in `AccountRepository`, though a durable store also needs the
  transaction boundaries, durable idempotency and recovery described above.
- Everything one account needs to decide is in one object, so a decision never spans two locks.
- The in-memory repository hands out the live aggregate, so callers must hold the account's lock
  (or, for a day close, the day gate's write side) while using it. A persistent adapter would load and save instead.

## Alternatives considered
- **A port for every collaborator** (journal, holds, accruals, idempotency, event source, output):
  textbook-complete, but most would be interfaces with one implementation and nothing to swap.
- **Package by feature with no layers:** simplest, but nothing separates the rules from the storage
  and the threading, and nothing checks that they stay separate.
