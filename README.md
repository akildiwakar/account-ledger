# account-ledger

An in-memory account ledger core: append-only, value-dated, and designed for concurrent requests to the
same account. It replays a six-day event stream for two accounts and prints, per day, the closing ledger
balance, fees assessed, authorization states and errors.

No web layer, no persistence, no UI, no runtime dependencies.

## Requirements

JDK 21 or newer. Nothing else: `./mvnw` downloads the right Maven on first use.

## Running

```sh
./mvnw clean test                             # the full suite, expected green
./mvnw -q compile && java -cp target/classes ledger.adapter.in.replay.ReplayMain   # print the replay report
./mvnw test -Pknown-failure                   # the one deliberately failing test, expected to FAIL
```

The replay's expected output is committed at
[`src/test/resources/golden/replay.txt`](src/test/resources/golden/replay.txt), and `ReplayGoldenTest`
checks the printed report against it byte for byte.

### The deliberately failing test

[`FeesOutliveTheirCauseTest`](src/test/java/ledger/knownfailure/FeesOutliveTheirCauseTest.java) is tagged
`known-failure` and excluded from `./mvnw clean test`, so the normal build stays green. It asserts that no day
ending in credit carries an overdraft fee, and fails on Days 2, 4 and 5. The test's comments explain why
the design behaves this way and what fixing it would take.

### Docker (optional)

Maven is the primary way to build and run. Docker is there for an isolated, reproducible run, using Java 21
inside the image. Only `pom.xml`, `mvnw`, `.mvn/` and `src/` are sent to the build (see `.dockerignore`), so
local build output (`target/`), git metadata and docs never reach it. Anything else sitting under `src/` is
sent too, so build from a clean checkout.

```sh
docker build -t account-ledger .                    # runtime image (JRE 21 only): runs the replay and exits
docker run --rm account-ledger                      # print the report
docker run --rm account-ledger | diff - src/test/resources/golden/replay.txt   # no output = identical

docker build --target test -t account-ledger-test . # JDK 21 image with the build and its tests
docker run --rm --network none account-ledger-test                         # the full suite, offline
docker run --rm --network none account-ledger-test test -Pknown-failure    # the failing test, expected to FAIL
```

## Reading the report

One section per business day, then a summary.

```
Day 5
Events
  E7   DEBIT      ACC-001  AED 620.00, value Day 2 (back-valued)
      -> POSTED AED -620.00
  E8   AUTHORIZE  ACC-001  Auth-B hold AED 90.00
      -> DECLINED, available would have been AED -245.00
Accounts at close
  ACC-001  closing ledger balance AED -230.00  |  available AED -230.00
      fees assessed: AED 25.00 for Day 2, AED 25.00 for Day 4, AED 25.00 for Day 5
      authorizations: Auth-A SETTLED (...), Auth-B DECLINED (requested AED 90.00)
Errors
  none
```

- **Events**: every event processed that day, in the order it arrived, with what the ledger did:
  `POSTED`, `APPROVED`, `DECLINED`, `VOIDED`, `REJECTED <reason>`, or `DUPLICATE`. *(back-valued)* is
  printed when the value day differs from the event's original booking day; in this stream that is always
  an earlier value day (E7, E9). `[late: booked Day 5, processed Day 6]`
  marks an event that arrived after its original booking day had closed (E10): it is processed on the open
  day, its processing day. A decline is a normal outcome, not an error.
- **Accounts at close**: each account after the day's close.
  - *Closing ledger balance*: the day's balance as known at that moment.
  - *Available*: ledger balance minus active holds.
  - *Fees assessed*: the fees charged by this close, each against the day that was overdrawn. On Day 5,
    E7 makes Days 2, 4 and 5 negative, so all three are charged at once.
  - *Authorizations*: every authorization's state at the close.
- **Errors**: rejected events (with a reason code) and anything the close couldn't do, such as an
  overdrawn account with no fee schedule.
- **Restated history** (at the end): each day's closing balance *as known then* next to the same day
  *restated* with everything known at the end. Day 2 reads 250.00 then and 225.00 restated: E7 and E9
  cancel each other, and the fee doesn't. The interest row shows each day's accrual, which sums exactly to
  what was capitalized.

## Results

| | |
|---|---|
| ACC-001 at end of Day 6 | **AED 390.93** (3 fees of 25.00, interest 0.93) |
| ACC-002 at end of Day 6 | **BHD 10.008** (3.334 + 3.333 + 3.333, interest 0.008) |
| Auth-A | approved (50.00 left available), settled for 185.00, 15.00 released |
| Auth-B | declined (available would have been −245.00) |
| E6 | rejected: no authorization Auth-Z |
| E10 | arrives after E9: original booking day 5, value day 5, processing day 6 (late); ACC-002's Day 5 balance as known that day is 0.000, restated 10.000 |

## How it's built

```
 adapters                     application                              domain
 Replay, DayReportPrinter ──▶ Ledger (inbound port)                    AccountLedger, one per account:
                              LedgerService                            entries, holds, accruals,
                                day gate, event identities,        ──▶ fee days, close plan/commit
                                claims, account locks, event log       Money, Rate, BusinessDay, policies
 InMemoryAccountRepository ◀─ AccountRepository (outbound port)
```

Dependencies point inwards only; `ArchitectureTest` enforces it. The full component diagram is on page 1 of
[docs/architecture.pdf](docs/architecture.pdf).

- **Domain** (`ledger.domain`): money as exact minor units, business days, and one aggregate per account
  that holds its entries, holds, fee days and interest accruals and enforces every rule. No I/O, no locks.
- **Application** (`ledger.application`): the use cases, plus all concurrency. A day gate stops events
  and the day close from overlapping. Event-id claims make delivery idempotent. A lock per account makes
  "check available, then hold" one step.
- **Adapters** (`ledger.adapter`): in-memory storage, and the replay with its report printer.

Everything is in memory: the all-or-nothing guarantees cover refused instructions and concurrent readers,
not crashes. The reasons are in [docs/adr/](docs/adr/). The concurrency tests release up to 1,000 virtual threads at
once and repeat 20 times. In measured runs, removing any one concurrency mechanism made a test fail in
8 to 20 of 20 runs (NUMBERS.md). That is a measurement of a race, not a guarantee: detection depends on thread
scheduling.

## Documents

| Document | What it covers |
|---|---|
| [docs/SPEC.md](docs/SPEC.md) | Requirements with IDs, the event stream, the criteria with verdicts, expected results |
| [AMBIGUITIES.md](AMBIGUITIES.md) | Every ambiguity, how it was resolved, and what the other reading would give |
| [REJECTED.md](REJECTED.md) | The four refused criteria with their arithmetic, and abandoned approaches |
| [NUMBERS.md](NUMBERS.md) | Every constant: why that value, and what half of it would do |
| [docs/adr/](docs/adr/) | Engineering decisions: money, journal design, concurrency, toolchain, hexagonal layout, close and failure handling |
| [docs/architecture.pdf](docs/architecture.pdf) | Architecture and trade-offs (source: `docs/architecture.html`) |
| [docs/ai-workflow.md](docs/ai-workflow.md) | How AI assistance was used, what it caught, and its limits |
| `WORKLOG.md` | Timestamped log of the work |

## Repository layout

```
AGENTS.md, CLAUDE.md     instructions for AI assistants working in this repo
.claude/                 shared Claude Code settings, hooks, skills and review subagents
.github/workflows/ci.yml build and test on JDK 21 and 25
Dockerfile, .dockerignore optional container build: tests, and the replay as a one-shot container
docs/                    specification, decision records, AI workflow
src/main/java/ledger/
  domain/                the rules: money, business days, the per-account aggregate, fee and interest policies
  application/           use cases, ports, and concurrency (day gate, event claims, account locks)
  adapter/               in-memory storage; the replay and its report
src/test/java/ledger/    tests: domain, concurrency, acceptance criteria, sensitivity, golden replay, architecture
src/test/resources/golden/replay.txt   the expected report
```
