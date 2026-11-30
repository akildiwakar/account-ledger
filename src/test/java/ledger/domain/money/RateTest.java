package ledger.domain.money;

import static ledger.domain.money.Currency.AED;
import static ledger.domain.money.Currency.BHD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RateTest {

    private static final Rate DAILY_INTEREST = Rate.ofBasisPoints(4);

    // SPEC: R5 (the six restated ACC-001 balances and what each accrues)
    @ParameterizedTest
    @CsvSource({
        "250.00, 0.10",
        "225.00, 0.09",
        "625.00, 0.25",
        "415.00, 0.17",
        "390.00, 0.16",
        "465.00, 0.19",
    })
    void accruesFourBasisPointsRoundedToTheCurrencyScale(String balance, String accrual) {
        assertEquals(Money.of(accrual, AED), DAILY_INTEREST.applyTo(Money.of(balance, AED)));
    }

    // SPEC: R5
    @Test
    void accruesOnBhdAtThreeDecimals() {
        assertEquals(Money.of("0.004", BHD), DAILY_INTEREST.applyTo(Money.of("10.000", BHD)));
    }

    // NUMBERS: below 12.50 AED an account earns nothing at 4 bps; 12.50 is an exact tie.
    @Test
    void roundsAnExactHalfAwayFromZero() {
        assertEquals(Money.of("0.01", AED), DAILY_INTEREST.applyTo(Money.of("12.50", AED)));
        assertEquals(Money.of("0.00", AED), DAILY_INTEREST.applyTo(Money.of("12.49", AED)));
        assertEquals(Money.of("0.001", BHD), DAILY_INTEREST.applyTo(Money.of("1.250", BHD)));
        assertEquals(Money.of("-0.01", AED), DAILY_INTEREST.applyTo(Money.of("-12.50", AED)));
    }

    @Test
    void refusesANegativeRate() {
        assertThrows(IllegalArgumentException.class, () -> Rate.ofBasisPoints(-1));
    }
}
