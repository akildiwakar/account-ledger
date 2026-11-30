# 0001. Money is a `long` count of minor units per currency

- **Status:** Accepted
- **Date:** 2026-11-29

## Context
The ledger holds AED (2 decimal places) and BHD (3). The rules require amounts to be stored and rounded
at their own precision, daily interest to sum exactly to the capitalized total, and an amount to be split
into instalments without losing a minor unit. Any representation that can't express those amounts exactly
puts an error upstream of every balance.

## Decision
- `Money` is a record of a `long` minor-unit count and a `Currency`; the currency carries its scale.
- Arithmetic uses `Math.addExact` / `subtractExact` / `multiplyExact`: overflow stops the program instead
  of wrapping.
- Mixing currencies in one operation throws.
- Parsing refuses input with more decimals than the currency allows. Nothing is rounded on the way in.
- Rounding happens in one named place, the interest calculation, using HALF_UP.
- Rates are integer basis points (4 bps = 0.04%), so the rate itself is exact.

## Consequences
- Equality is exact and cheap: 10.000 BHD is one value, never `10.0` vs `10.000`.
- Splitting is explicit: an allocation function returns parts that sum to the input; any leftover minor
  units go one each to the first parts (10.000 / 3 = 3.334, 3.333, 3.333).
- Display needs formatting through the currency's scale.

## Alternatives considered
- **`double`**: can't represent 0.1 exactly. Disqualified for money.
- **`BigDecimal`**: exact, but its `equals` depends on scale (`2.0` ≠ `2.00`), nothing stops two scales
  mixing in one balance, and it allocates on every operation. Usable at the edges (parsing, display),
  but not as the domain type.
