# AGENTS.md

Guidance for anyone, human or AI agent, changing this repository. `CLAUDE.md` imports this file and adds
Claude Code specifics.

## What this is

An in-memory account ledger core: append-only, value-dated, safe under concurrent requests. It replays a
fixed six-day event stream for two accounts (AED and BHD) and prints, per day, the closing ledger balance,
fees assessed, authorization states and errors. No web layer, persistence, UI or database.

- Requirements and acceptance criteria: [docs/SPEC.md](docs/SPEC.md)
- Engineering decisions: [docs/adr/](docs/adr/)
- How the assignment's ambiguities were resolved: `AMBIGUITIES.md`, `REJECTED.md`, `NUMBERS.md`

## Commands

| Task | Command |
|---|---|
| Full test suite (the known-failure test is excluded) | `./mvnw test` |
| One test class | `./mvnw test -Dtest=MoneyTest` |
| One test method | `./mvnw test -Dtest='MoneyTest#refusesMoreDecimalsThanTheCurrencyHoldsInsteadOfRounding'` |
| A class whose tests are in nested classes | `./mvnw test -Dtest='AccountLedgerTest*'` |
| Compile main and test code only | `./mvnw -q test-compile` |
| Full build, as CI runs it | `./mvnw -B clean verify` |
| Print the replay report | `./mvnw -q compile && java -cp target/classes ledger.adapter.in.replay.ReplayMain` |
| The deliberately failing test (expected to fail) | `./mvnw test -Pknown-failure` |

The golden report is `src/test/resources/golden/replay.txt`; `ReplayGoldenTest` compares byte for byte.

Java 21 (`maven.compiler.release=21`). Warnings are errors (`-Xlint:all -Werror`).

## Layout: a light hexagon (docs/adr/0005)

Target layout; packages appear as they're built. Dependencies point inwards only:
adapter → application → domain. `ArchitectureTest` enforces it.

| Package | Responsibility |
|---|---|
| `ledger.domain.money` | `Currency` (scale), `Money` (long minor units, even splits), `Rate` (basis points, the one rounding) |
| `ledger.domain.time` | `BusinessDay` |
| `ledger.domain.account` | `AccountLedger`, the per-account aggregate: entries, holds, fees charged, interest accruals; the balance function; reason codes |
| `ledger.domain.policy` | Overdraft fee and interest policies (pure functions over balances) |
| `ledger.application` | Use cases (submit event, close day, queries), outcomes, and all concurrency: per-account locks, the day gate, idempotency claims |
| `ledger.application.port.in` | `Ledger`, the inbound port, and the event types it accepts |
| `ledger.application.port.out` | `AccountRepository`, where aggregates live |
| `ledger.adapter.out.memory` | In-memory `AccountRepository` |
| `ledger.adapter.in.replay` | The assignment's event stream, the replay entry point, the report printer |

The domain has no I/O, no locks and no threads. Anything about *when* or *how concurrently* code runs
belongs in the application layer.

## Invariants: never break these

1. **Money is exact.** `long` minor units per currency. No `double` or `float` anywhere in `src/main`.
   Input with more decimals than the currency allows is refused, never rounded. Rounding happens only in
   the interest calculation (HALF_UP). Overflow throws (`Math.*Exact`).
2. **Append-only.** No API updates or deletes an entry. Corrections are new entries; a reversal negates
   every entry of the event it targets.
3. **All or nothing per event.** An event's entries are appended together. Validate everything first,
   append once, then apply only effects that can't fail on valid input (placing or releasing a hold).
   This is about validation failures and concurrent readers; nothing is durable (in memory only).
4. **Two time dimensions.** Every balance is a sum over entries with `valueDay ≤ v` and
   `processingDay ≤ k`. Never compute a balance any other way. (Terms: an event's *original booking day*
   is `LedgerEvent.bookedOn`; its *processing day* is the open day it was processed on; for a late event
   they differ.)
5. **Fees:** at most one per account per value day; only when that day's closing balance is strictly
   negative; booked with the negative day as its value date.
6. **Interest:** at capitalization, the capitalized amount equals the sum of the daily accrual records,
   exactly. A later back-dated restatement can make them differ; that is reported
   (`INTEREST_RESTATED_AFTER_CAPITALIZATION`) for a manual adjustment, not posted automatically.
7. **Concurrency.** Two lock levels, always taken in this order: the day gate, then one account's lock.
   Every submit and every account query holds the gate's *read* side for its whole duration and touches an
   aggregate only under that account's lock. `closeDay` holds the gate's *write* side, which waits for every
   in-flight submit and query and blocks new ones. While it runs no other thread can be inside any
   aggregate, so the close takes no account locks. Never hold two account locks; if a future command
   needs two, acquire them in account-id order.
8. **Nothing fails silently.** Every rejected event carries a reason code and appears in that day's
   errors. A declined authorization is a business outcome, not an error.
9. **Deterministic output.** No wall clock, no randomness, no iteration over unordered maps in anything
   that's printed or compared.

## Policy decisions are owned by a human

The fee, interest, settlement and reversal policies were chosen deliberately and are documented with the
number each alternative would have produced. Don't change one as a side effect of another change. If a
test suggests a policy is wrong, stop and raise it with the maintainer.

The expected replay output (the golden test) is the contract. Never change an expected number to make a
test pass. If the golden output looks wrong, say why and stop.

## Conventions

- Records for values, sealed interfaces for closed sets (commands, outcomes), exhaustive `switch` with
  no `default` on sealed types.
- Classes are `final` unless designed for extension. No setters. Constructors validate.
- No frameworks, no reflection, no runtime dependencies.
- Use the domain's words: original booking day, value day, processing day, hold, settlement, reversal,
  accrual, capitalization.
- Comments explain *why*. If a comment explains *what*, rename something instead.
- Tests are JUnit 5. Each test name states a behaviour (`declinesWhenHoldWouldMakeAvailableNegative`).
  Every new behaviour lands with a test that failed before the change.

## Workflow

1. **Understand first.** Read the relevant code, `docs/SPEC.md` and the ADRs before changing anything.
2. **Plan non-trivial changes** and agree on the plan before writing code.
3. **Test first.** Write the failing test that describes the behaviour.
4. **Smallest change** that makes it pass. No unrelated refactors in the same change.
5. **Verify with evidence:** run `./mvnw test` and quote the result. "Should work" isn't evidence.
6. **Explain the change** in plain language: what, why, and which invariant it touches. The maintainer
   has to be able to defend every line without help.
7. **The maintainer commits.** One feature per commit. Agents don't commit, push or rewrite history.

## Don't

- Add a runtime dependency.
- Use floating point for money, or round anywhere except the interest calculation.
- Catch an exception and carry on as if nothing happened.
- Edit `WORKLOG.md`. The maintainer writes it.
- Commit, push, amend, rebase or force-push.
