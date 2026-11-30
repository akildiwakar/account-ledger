package ledger.adapter.in.replay;

import static ledger.adapter.in.replay.Assignment.ACC_001;
import static ledger.adapter.in.replay.Assignment.LAST_DAY;
import static org.junit.jupiter.api.Assertions.assertEquals;

import ledger.application.LedgerService;
import ledger.domain.account.Entry;
import ledger.domain.account.EntryKind;
import ledger.domain.money.Currency;
import ledger.domain.money.Money;
import ledger.domain.money.Rate;
import ledger.domain.policy.InterestPolicy;
import ledger.domain.policy.OverdraftFeePolicy;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The "why this value and not half of it" claims in NUMBERS.md, replayed rather than argued. */
class SensitivityTest {

    // NUMBERS: the fee sits 5.00 below a cliff. Above 30.00, Day 3 goes negative and a fourth fee follows.
    @ParameterizedTest(name = "fee {0} -> {1} fees, final {2}")
    @CsvSource({
        "12.50, 3, 428.48",
        "25.00, 3, 390.93",
        "30.00, 3, 375.90",
        "30.01, 4, 345.82",
        "50.00, 4, 265.75",
    })
    void overdraftFeeAmount(String fee, int expectedFees, String expectedFinal) {
        LedgerService ledger = replay(new OverdraftFeePolicy(aed(fee)), Assignment.INTEREST);

        long fees = ledger.entries(ACC_001).stream().map(Entry::kind).filter(k -> k == EntryKind.OVERDRAFT_FEE).count();
        assertEquals(expectedFees, fees);
        assertEquals(aed(expectedFinal), ledger.balance(ACC_001, LAST_DAY, LAST_DAY));
    }

    // NUMBERS: at half the rate, Day 2 (225.00 -> 0.045) and Day 3 (625.00 -> 0.125) are exact ties, so the rounding mode matters.
    @ParameterizedTest(name = "{0} bp/day -> final {1}")
    @CsvSource({
        "1, 390.23",
        "2, 390.47",
        "4, 390.93",
        "8, 391.83",
    })
    void dailyInterestRate(int basisPoints, String expectedFinal) {
        LedgerService ledger = replay(Assignment.FEES, new InterestPolicy(Rate.ofBasisPoints(basisPoints), LAST_DAY));

        assertEquals(aed(expectedFinal), ledger.balance(ACC_001, LAST_DAY, LAST_DAY));
    }

    private static LedgerService replay(OverdraftFeePolicy fees, InterestPolicy interest) {
        LedgerService ledger = Assignment.newLedger(fees, interest);
        new Replay(ledger, Assignment.eventsAsListed()).runThrough(LAST_DAY);
        return ledger;
    }

    private static Money aed(String amount) {
        return Money.of(amount, Currency.AED);
    }
}
