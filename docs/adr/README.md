# Architecture decision records

One file per decision that shapes the code: what I chose, what I gave up, and what would make me
revisit it. Interpretations of the assignment's rules live elsewhere (`AMBIGUITIES.md`, `REJECTED.md`);
these records cover engineering choices.

| ADR | Decision | Status |
|---|---|---|
| [0001](0001-money-as-minor-units.md) | Money is a `long` count of minor units per currency | Accepted |
| [0002](0002-append-only-value-dated-journal.md) | Single-sided, append-only journal; balances are queried by value day and processing day | Accepted |
| [0003](0003-single-writer-per-account.md) | Concurrency: one writer per account, a day-close gate, idempotent event ids | Accepted |
| [0004](0004-java-21-no-runtime-dependencies.md) | Java 21, Maven wrapper, no runtime dependencies | Accepted |
| [0005](0005-light-hexagonal-architecture.md) | Light hexagonal architecture; the account is the aggregate and the unit of locking | Accepted |
| [0006](0006-day-close-and-failure-handling.md) | Day close: plan then commit, failures isolated per account, idempotent by day; retryable rejections | Accepted |

New records copy [template.md](template.md). Once committed, an accepted record isn't rewritten; a later
record supersedes it and both stay.
