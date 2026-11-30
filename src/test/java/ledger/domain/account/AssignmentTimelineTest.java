package ledger.domain.account;

import static ledger.domain.money.Currency.AED;
import static ledger.domain.money.Currency.BHD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import ledger.domain.account.Authorization.Status;
import ledger.domain.money.Money;
import ledger.domain.money.Rate;
import ledger.domain.policy.InterestPolicy;
import ledger.domain.policy.OverdraftFeePolicy;
import ledger.domain.time.BusinessDay;
import org.junit.jupiter.api.Test;

/**
 * The assignment's ten events applied straight to the two account aggregates, day by day, with no
 * application layer in between. If these numbers are right, the rules are right; the application and
 * the report only have to carry them.
 */
class AssignmentTimelineTest {

    private static final OverdraftFeePolicy FEES = new OverdraftFeePolicy(aed("25.00"));
    private static final InterestPolicy INTEREST = new InterestPolicy(Rate.ofBasisPoints(4), day(6));

    private final AccountLedger acc001 = new AccountLedger(new AccountId("ACC-001"), AED, day(1));
    private final AccountLedger acc002 = new AccountLedger(new AccountId("ACC-002"), BHD, day(1));
    private final DayClose[] acc001Closes = new DayClose[7];

    @Test
    void replaysTheAssignmentToItsExpectedNumbers() {
        // Day 1
        acc001.credit(id("E1"), aed("1200.00"), 1, day(1), day(1));
        acc001.debit(id("E2"), aed("950.00"), day(1), day(1));
        closeAll(1);
        assertEquals(aed("250.00"), acc001.balance(day(1), day(1)));

        // Day 2
        AuthorizationResult authA = acc001.authorize(id("E3"), new AuthorizationId("Auth-A"), aed("200.00"), day(2));
        assertEquals(Status.ACTIVE, authA.authorization().status());
        assertEquals(aed("50.00"), authA.availableAfter());
        closeAll(2);
        assertEquals(aed("250.00"), acc001.balance(day(2), day(2)), "C5's rule on Auth-A: the hold leaves the ledger balance alone");

        // Day 3
        acc001.credit(id("E4"), aed("400.00"), 1, day(3), day(3));
        closeAll(3);
        assertEquals(aed("650.00"), acc001.balance(day(3), day(3)));

        // Day 4
        acc001.settle(id("E5"), new AuthorizationId("Auth-A"), aed("185.00"), day(4), day(4)); // C3
        LedgerRejection e6 = assertThrows(LedgerRejection.class,
                () -> acc001.settle(id("E6"), new AuthorizationId("Auth-Z"), aed("180.00"), day(4), day(4)));
        assertEquals(ReasonCode.UNKNOWN_AUTHORIZATION, e6.reason()); // C4
        closeAll(4);
        assertEquals(aed("465.00"), acc001.balance(day(4), day(4)));
        assertEquals(aed("465.00"), acc001.available(day(4)), "the unused 15.00 of Auth-A is released");

        // Day 5
        acc001.debit(id("E7"), aed("620.00"), day(2), day(5));
        assertEquals(aed("-370.00"), acc001.balance(day(2), day(5)), "C1: Day 2 as known on Day 5, before fees");
        AuthorizationResult authB = acc001.authorize(id("E8"), new AuthorizationId("Auth-B"), aed("90.00"), day(5));
        assertEquals(Status.DECLINED, authB.authorization().status());
        assertEquals(aed("-245.00"), authB.availableAfter());
        closeAll(5);
        assertEquals(List.of(day(2), day(4), day(5)), feeDays(acc001Closes[5]), "C2 refused: three fees, not one");
        assertEquals(aed("5.00"), acc001.balance(day(3), day(5)), "Day 3 stays in credit, so no fee");
        assertEquals(aed("-230.00"), acc001.balance(day(5), day(5)));

        // Day 6: E9, then E10, which was booked on Day 5 but arrives after E9: processed today, worth Day 5
        acc001.reverse(id("E9"), id("E7"), day(2), day(6));
        acc002.credit(id("E10"), bhd("10.000"), 3, day(5), day(6));
        closeAll(6);
        assertEquals(bhd("0.000"), acc002.balance(day(5), day(5)), "Day 5 as known then");
        assertEquals(bhd("10.000"), acc002.balance(day(5), day(6)), "Day 5 restated");

        // C6 refused: the fees stay after E9, so the restated days sit 25.00 per fee below their pre-E7 values
        assertEquals(
                List.of(aed("250.00"), aed("225.00"), aed("625.00"), aed("415.00"), aed("390.00")),
                List.of(1, 2, 3, 4, 5).stream().map(d -> acc001.balance(day(d), day(6))).toList());

        // R5 and C8: restated accruals per value day, and a capitalization that is exactly their sum
        assertEquals(
                List.of(aed("0.10"), aed("0.09"), aed("0.25"), aed("0.17"), aed("0.16"), aed("0.16")),
                List.of(1, 2, 3, 4, 5, 6).stream().map(this::netAccrualOnAcc001).toList());
        assertEquals(aed("0.93"), acc001Closes[6].interestCapitalized().orElseThrow().amount());

        assertEquals(aed("390.93"), acc001.balance(day(6), day(6)));
        assertEquals(bhd("10.008"), acc002.balance(day(6), day(6)));
    }

    private void closeAll(int n) {
        acc001Closes[n] = acc001.close(day(n), FEES, INTEREST);
        acc002.close(day(n), FEES, INTEREST);
    }

    private Money netAccrualOnAcc001(int valueDay) {
        return acc001.accruals().stream()
                .filter(record -> record.valueDay().equals(day(valueDay)))
                .map(AccrualRecord::amount)
                .reduce(aed("0"), Money::plus);
    }

    private static List<BusinessDay> feeDays(DayClose close) {
        return close.feesCharged().stream().map(Entry::valueDay).toList();
    }

    private static BusinessDay day(int n) {
        return BusinessDay.of(n);
    }

    private static Money aed(String amount) {
        return Money.of(amount, AED);
    }

    private static Money bhd(String amount) {
        return Money.of(amount, BHD);
    }

    private static EventId id(String value) {
        return new EventId(value);
    }
}
