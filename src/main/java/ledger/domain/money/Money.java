package ledger.domain.money;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * An exact amount: a signed count of the currency's minor units (fils). See docs/adr/0001.
 *
 * <p>Nothing here rounds. Text with more decimals than the currency holds is refused, arithmetic that
 * would overflow throws, and amounts in different currencies never combine.
 */
public record Money(long minor, Currency currency) implements Comparable<Money> {

    private static final Pattern PLAIN_DECIMAL = Pattern.compile("-?\\d+(\\.\\d+)?");

    public Money {
        Objects.requireNonNull(currency, "currency");
        if (minor == Long.MIN_VALUE) {
            // Its negation doesn't fit in a long, and reversals negate amounts.
            throw new IllegalArgumentException("amount out of range");
        }
    }

    public static Money zero(Currency currency) {
        return new Money(0, currency);
    }

    /**
     * Parses a plain decimal such as {@code "1200.00"} or {@code "-3.334"}.
     *
     * @throws IllegalArgumentException if the text isn't a plain decimal, has more decimal places than
     *     the currency's scale (even if they are zeros), or is too large
     */
    public static Money of(String amount, Currency currency) {
        Objects.requireNonNull(amount, "amount");
        if (!PLAIN_DECIMAL.matcher(amount).matches()) {
            throw new IllegalArgumentException("not a plain decimal amount: '" + amount + "'");
        }
        int point = amount.indexOf('.');
        if (point >= 0 && amount.length() - point - 1 > currency.scale()) {
            // Refused even when the extra digits are zeros: "1.230" for AED suggests a currency mix-up.
            throw new IllegalArgumentException(
                    amount + " has more decimal places than " + currency + " allows (" + currency.scale() + ")");
        }
        try {
            // BigDecimal is used only to read the text; the value is held as a long.
            long minor = new BigDecimal(amount).movePointRight(currency.scale()).longValueExact();
            return new Money(minor, currency);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(
                    amount + " doesn't fit " + currency + " at " + currency.scale() + " decimal places", e);
        }
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.addExact(minor, other.minor), currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.subtractExact(minor, other.minor), currency);
    }

    public Money negate() {
        return new Money(-minor, currency);
    }

    public boolean isNegative() {
        return minor < 0;
    }

    public boolean isPositive() {
        return minor > 0;
    }

    public boolean isZero() {
        return minor == 0;
    }

    /**
     * Splits into {@code parts} amounts that differ by at most one minor unit and sum exactly to this
     * amount. The leftover units go to the first parts: 10.000 / 3 is 3.334, 3.333, 3.333.
     *
     * @throws IllegalArgumentException if {@code parts < 1} or any part would be zero
     */
    public List<Money> splitEvenly(int parts) {
        if (parts < 1) {
            throw new IllegalArgumentException("parts must be at least 1, was " + parts);
        }
        if (Math.abs(minor) < parts) {
            throw new IllegalArgumentException(this + " can't be split into " + parts + " non-zero parts");
        }
        long base = minor / parts;
        long leftover = minor % parts; // same sign as minor, so negative amounts split symmetrically
        List<Money> result = new ArrayList<>(parts);
        for (int i = 0; i < parts; i++) {
            long extra = i < Math.abs(leftover) ? Long.signum(leftover) : 0;
            result.add(new Money(base + extra, currency));
        }
        return List.copyOf(result);
    }

    @Override
    public int compareTo(Money other) {
        requireSameCurrency(other);
        return Long.compare(minor, other.minor);
    }

    /** The amount at the currency's scale, e.g. {@code "-230.00"} or {@code "10.008"}. */
    public String toPlainString() {
        return BigDecimal.valueOf(minor, currency.scale()).toPlainString();
    }

    @Override
    public String toString() {
        return currency + " " + toPlainString();
    }

    private void requireSameCurrency(Money other) {
        if (other.currency != currency) {
            throw new IllegalArgumentException("currency mismatch: " + currency + " and " + other.currency);
        }
    }
}
