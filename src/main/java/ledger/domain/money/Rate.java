package ledger.domain.money;

/**
 * A rate in whole basis points (1 bp = 0.01%), so the rate itself is exact. 0.04% is 4 bp.
 *
 * <p>Applying a rate is the only place this codebase rounds: to the currency's scale, half away from
 * zero (HALF_UP). At 4 bp, 12.50 AED accrues 0.005 and rounds to 0.01.
 */
public record Rate(int basisPoints) {

    private static final long BASIS_POINTS_PER_UNIT = 10_000;

    public Rate {
        if (basisPoints < 0) {
            throw new IllegalArgumentException("rate can't be negative: " + basisPoints + " bp");
        }
    }

    public static Rate ofBasisPoints(int basisPoints) {
        return new Rate(basisPoints);
    }

    /** {@code amount × rate}, rounded half away from zero to the amount's currency scale. */
    public Money applyTo(Money amount) {
        long scaled = Math.multiplyExact(amount.minor(), (long) basisPoints);
        long quotient = scaled / BASIS_POINTS_PER_UNIT;
        long remainder = scaled % BASIS_POINTS_PER_UNIT; // carries the sign of the amount
        if (Math.abs(remainder) * 2 >= BASIS_POINTS_PER_UNIT) {
            quotient += Long.signum(remainder);
        }
        return new Money(quotient, amount.currency());
    }
}
