# NUMBERS.md

Every constant in the ledger: why it has that value, and what half of it would do. The assignment
*gives* some constants and I *chose* the rest. The two groups are kept apart, because presenting a given
number as a choice (or the reverse) would hide where the judgement actually was.

Claims marked **(tested)** are asserted by the suite; the table rows come from `SensitivityTest`, which
replays the whole stream with the constant changed.

## Given by the assignment

### Overdraft fee: AED 25.00

The fee is 5.00 below a cliff. During the Day 5 close, Day 3's balance is
`−370.00 − fee + 400.00 = 30.00 − fee`, so whether Day 3 is charged depends on the fee itself:

| Fee | Day 3 at the Day 5 close | Fees charged | ACC-001 at end of Day 6 |
|---|---|---|---|
| 12.50 (half) | +17.50 | 3: Days 2, 4, 5 | 428.48 |
| **25.00** | **+5.00** | **3: Days 2, 4, 5** | **390.93** |
| 30.00 | 0.00 | 3: Days 2, 4, 5 (zero is not negative) | 375.90 |
| 30.01 | −0.01 | 4: Days 2, 3, 4, 5 | 345.82 |
| 50.00 (double) | −20.00 | 4: Days 2, 3, 4, 5 | 265.75 |

**(tested)** Halving it changes the amounts but not which days are charged. Anything above 30.00 adds a
fourth fee, because a fee lowers every later day before that day is judged.

### Daily interest: 0.04% (4 basis points)

About 14.6% a year, simple. Two things depend on its size:

- **Dust threshold.** At 4 bp, a balance below AED 12.50 earns nothing: 12.49 × 0.0004 = 0.004996,
  which rounds to 0.00. 12.50 earns exactly 0.005, a tie, which rounds up to 0.01. For BHD the threshold
  is 1.250. **(tested)**
- **Whether the rounding mode matters.** None of the six restated balances lands on a tie at 4 bp
  (250.00 → 0.100, 225.00 → 0.090, 625.00 → 0.250, 415.00 → 0.166, 390.00 → 0.156). At **half the rate**,
  two days tie: Day 2's 225.00 earns exactly 0.045 and Day 3's 625.00 exactly 0.125. HALF_UP gives 0.05
  and 0.13; HALF_EVEN gives 0.04 and 0.12. So the capitalized total is 0.47 with HALF_UP and 0.45 with
  HALF_EVEN. Halving the rate turns the rounding mode from irrelevant into decisive.

| Rate | Interest | ACC-001 at end of Day 6 |
|---|---|---|
| 1 bp | 0.23 | 390.23 |
| 2 bp (half) | 0.47 | 390.47 |
| **4 bp** | **0.93** | **390.93** |
| 8 bp (double) | 1.83 | 391.83 |

**(tested)**

### AED 2 decimal places, BHD 3

ISO 4217. Precision is per currency rather than global, which is why `Money` carries its currency.
BHD's third place is also what makes 10.000 / 3 impossible to split evenly. **(tested)**

### Three instalments

The smallest count that can't split BHD 10.000 evenly at three decimals. Two parts would be 5.000 each
and exercise nothing; three forces a leftover fils: 3.334 + 3.333 + 3.333. **(tested)**

### Six days

E7 (booked Day 5) and E9 (booked Day 6) are what move history backwards. Half the window (three days)
contains neither, so there would be no overdraft, no fee and nothing to restate.

### Opening balances of zero

Both accounts open empty, so every balance is the sum of its entries and there is no opening entry.

## My choices

### Rounding: HALF_UP (ties away from zero, symmetric for negatives)

A simple, predictable convention that I chose: a tie always goes away from zero. It applies in exactly
one place, the interest calculation, so it can't compound. At the given rate nothing ties, so the choice
doesn't change any number here (see above for where it would). HALF_EVEN reduces systematic rounding
bias in large aggregates; I would revisit the choice if accruals were summed across millions of accounts.

### Leftover minor unit: on the first instalment

3.334, 3.333, 3.333. All three carry the same value day, so whether the extra fils goes first or last
changes no balance, fee or accrual. First is simply deterministic and easy to state.

### Back-value limit: 30 days (`AccountLedger.MAX_BACK_VALUE_DAYS`)

A value day more than 30 days before the processing day (the open day) is rejected as needing approval. It also bounds how
far back each close re-checks fees and interest. 30 covers a monthly statement cycle, so routine
corrections within the month go through. **Half (15)** would send ordinary month-end corrections to
approval. **Double (60)** doubles the history each close re-evaluates and lets corrections silently
restate two statement periods. **(tested)**

### Authorization expiry: 7 days (`AccountLedger.AUTHORIZATION_EXPIRY_DAYS`)

An active hold with no settlement for 7 days expires at that day's close and releases its funds. Seven
days is a common lifetime for a card hold. **Half (3)** would release holds that are still going to be
presented, so a late settlement finds no hold. **Double (14)** keeps a customer's money reserved for two
weeks for a purchase that may never complete. It never fires inside the six-day window. **(tested)**

### Over-settlement tolerance: zero

A settlement larger than its hold is rejected. The approval only proved the hold amount was available.
Real schemes allow a tolerance for tips or fuel, which would be a per-merchant-type setting; it's cut.
**(tested)**

### Thresholds: a fee needs strictly negative; an approval needs zero or more

A closing balance of exactly 0.00 is not overdrawn, and an authorization that leaves exactly 0.00
available is approved. Both follow the rule text ("is negative", "at or above zero"). **(tested)**

### Money as a 64-bit count of minor units

The largest representable amount is about 9.2 × 10¹⁸ minor units: 92 quadrillion AED, or 9.2
quadrillion BHD. **Half the width** (32 bits) would cap an account at about 21 million AED, which a real
ledger exceeds. Arithmetic uses
`Math.*Exact`, so overflow stops the program instead of wrapping. See
[ADR 0001](docs/adr/0001-money-as-minor-units.md).

### Lifetime turnover limit: `Long.MAX_VALUE / 10,000` per account, half of it for events

`AccountLedger.DEFAULT_TURNOVER_LIMIT`, about 9.2 × 10¹⁴ minor units (9.2 trillion AED). It limits an
account's **lifetime turnover**: the sum of the absolute values of every entry it has ever had,
reversals and fees included. **It is not a balance limit.** It never goes down, so an account that moved
money in and out can sit at 0.00 and still reach it.

Why it exists: every balance is a sum of some of those entries, so no balance can exceed the turnover,
and the ÷ 10,000 leaves room to apply any rate up to 100% (10,000 bp) without overflowing a `long`.
Checking it when an entry is written refuses an entry that would break the bound, so balance sums stay in
range. It doesn't cover rates above 10,000 bp or accumulated accrual sums; those rely on `Math.*Exact`.

**Two thresholds.** Incoming events may use only **half** the limit. The other half is reserved for what
closes must append (fees, interest capitalization). So an account at its event threshold stops accepting
events, but its closes keep running *from the reserve*: fees are still charged, holds still expire,
interest still accrues. **The reserve is finite.** Once closes use it up, any close of that account that
needs to post entries beyond the limit (a fee, a capitalization) fails and is reported (`CLOSE_FAILED`); a
close that needs no new entries can still succeed. At the default limit that would take an implausible volume of fees and
interest; with a small configured limit it happens quickly (tested). An earlier version had a single
threshold, and an account that reached it could never close again (REJECTED.md).

**Why that value.** It's the technical ceiling, not a business one. It is far beyond the scope of this
exercise, where ACC-001's entries over the whole replay total AED 4,050.93; I haven't sized it against
real account volumes. **Half the divisor** would allow balances where a high rate overflows. **A tighter limit**
(for example 10¹² minor units) would be a product setting, so the limit can be set per account. In
production, the snapshot proposed in the architecture document folds old entries into one carried
balance, and turnover would be counted from the snapshot, so the limit becomes per period rather than
lifetime. **(tested)**

### Instalments: 1 to 100 per credit (`AccountLedger.MAX_INSTALMENTS`)

A defensive limit I chose, not a claim that it fits every real repayment schedule. It allows 100
monthly instalments (over eight years) while stopping a single event from creating millions of entries. **Half (50)** would refuse a 60-month plan. Without a cap, one event
could exhaust memory. **(tested)**

### Rates as whole basis points

4 bp is the integer 4 over 10,000, which is exact. `0.0004` as a floating-point number isn't. The
limitation: a real product rate such as 4.75% a year ÷ 365 is about 1.30137 bp a day, which whole basis
points can't express. Production would hold rates as a ratio, with one documented rounding point.

### Concurrency test sizes

| Test | Size | Why that size |
|---|---|---|
| Concurrent authorizations | 1,000 holds of 1.00 against 100.00 | Exactly 100 can fit, so any lost update shows up as more than 100 approvals |
| Duplicate delivery | 64 copies of one event | Many more threads than cores, so deliveries genuinely overlap |
| Double settlement | 32 settlements of one authorization | Only one can win |
| Every concurrency test | repeated 20 times | See below |

Each test was checked against the bug it exists for: each mechanism was removed in turn, in a throwaway
copy of the code, and failing repetitions out of 20 were counted. The AI assistant ran these checks; they
were last re-run after the final code changes.

| Mechanism removed | Test that failed | Failing repetitions |
|---|---|---|
| Account lock | Concurrent authorizations | 20 / 20 |
| Account lock | Readers never see part of an event | 20 / 20 |
| Account lock | Closing while events arrive | 17–18 / 20 (varies run to run) |
| Account lock | Settling once under concurrent settlements | 8 / 20 |
| Event claims | Duplicate delivery posts once | 20 / 20 |
| Day gate (close takes the read side) | Closing while events arrive | 20 / 20 |
| Event identity map | One id raced with different contents; id reuse after a retryable rejection | 20 / 20 each |

These are observed results, not guarantees: whether a test catches a broken mechanism depends on thread
scheduling. The weakest detector caught its race in 8 of 20 runs, which is why every concurrency test repeats.
