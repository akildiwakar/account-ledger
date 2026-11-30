package ledger.domain.money;

import static ledger.domain.money.Currency.AED;
import static ledger.domain.money.Currency.BHD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {

    // SPEC: R2
    @Test
    void parsesAmountsIntoMinorUnitsOfTheirCurrency() {
        assertEquals(120_000, Money.of("1200.00", AED).minor());
        assertEquals(50, Money.of("0.5", AED).minor());
        assertEquals(-95_000, Money.of("-950.00", AED).minor());
        assertEquals(10_000, Money.of("10.000", BHD).minor());
        assertEquals(3_334, Money.of("3.334", BHD).minor());
    }

    // SPEC: R2
    @Test
    void refusesMoreDecimalsThanTheCurrencyHoldsInsteadOfRounding() {
        assertThrows(IllegalArgumentException.class, () -> Money.of("3.334", AED));
        assertThrows(IllegalArgumentException.class, () -> Money.of("3.3333", BHD));
    }

    @Test
    void refusesExtraDecimalPlacesEvenWhenTheyAreZeros() {
        // A third decimal on an AED amount is more likely a currency mix-up than a harmless zero.
        assertThrows(IllegalArgumentException.class, () -> Money.of("1.500", AED));
        assertEquals(1_500, Money.of("1.500", BHD).minor());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "abc", "1,200.00", "1e3", ".5", "5.", "+5", "--5", "1.2.3"})
    void refusesTextThatIsNotAPlainDecimal(String text) {
        assertThrows(IllegalArgumentException.class, () -> Money.of(text, AED));
    }

    // SPEC: R2
    @Test
    void printsAtTheCurrencyScale() {
        assertEquals("390.93", Money.of("390.93", AED).toPlainString());
        assertEquals("-230.00", Money.of("-230", AED).toPlainString());
        assertEquals("-0.05", Money.of("-0.05", AED).toPlainString());
        assertEquals("10.008", Money.of("10.008", BHD).toPlainString());
        assertEquals("0.000", Money.zero(BHD).toPlainString());
        assertEquals("AED 25.00", Money.of("25", AED).toString());
    }

    @Test
    void addsAndSubtractsWithinOneCurrency() {
        Money balance = Money.of("1200.00", AED).minus(Money.of("950.00", AED));
        assertEquals(Money.of("250.00", AED), balance);
        assertEquals(Money.of("-370.00", AED), balance.minus(Money.of("620.00", AED)));
        assertEquals(Money.of("370.00", AED), Money.of("-370.00", AED).negate());
    }

    @Test
    void refusesToMixCurrencies() {
        Money aed = Money.of("1.00", AED);
        Money bhd = Money.of("1.000", BHD);
        assertThrows(IllegalArgumentException.class, () -> aed.plus(bhd));
        assertThrows(IllegalArgumentException.class, () -> aed.minus(bhd));
        assertThrows(IllegalArgumentException.class, () -> aed.compareTo(bhd));
    }

    @Test
    void overflowStopsInsteadOfWrappingAround() {
        Money max = new Money(Long.MAX_VALUE, AED);
        assertThrows(ArithmeticException.class, () -> max.plus(Money.of("0.01", AED)));
        assertThrows(IllegalArgumentException.class, () -> Money.of("999999999999999999999", AED));
    }

    @Test
    void refusesTheOneValueThatCannotBeNegated() {
        assertThrows(IllegalArgumentException.class, () -> new Money(Long.MIN_VALUE, AED));
    }

    @Test
    void knowsItsSign() {
        assertTrue(Money.of("-0.01", AED).isNegative());
        assertTrue(Money.of("0.01", AED).isPositive());
        assertTrue(Money.zero(AED).isZero());
        assertTrue(Money.of("-0.01", AED).compareTo(Money.zero(AED)) < 0);
    }

    // SPEC: C7 (refused: 3 x 3.334 would be 10.002; the parts must sum to the whole)
    @Test
    void splitsEvenlyWithTheLeftoverMinorUnitOnTheFirstPart() {
        List<Money> parts = Money.of("10.000", BHD).splitEvenly(3);

        assertEquals(
                List.of(Money.of("3.334", BHD), Money.of("3.333", BHD), Money.of("3.333", BHD)), parts);
        assertEquals(Money.of("10.000", BHD), parts.stream().reduce(Money.zero(BHD), Money::plus));
    }

    @Test
    void splitsNegativeAmountsSymmetrically() {
        assertEquals(
                List.of(Money.of("-3.334", BHD), Money.of("-3.333", BHD), Money.of("-3.333", BHD)),
                Money.of("-10.000", BHD).splitEvenly(3));
    }

    @Test
    void refusesASplitThatWouldCreateAnEmptyPart() {
        assertThrows(IllegalArgumentException.class, () -> Money.of("0.002", BHD).splitEvenly(3));
        assertThrows(IllegalArgumentException.class, () -> Money.of("1.000", BHD).splitEvenly(0));
    }
}
