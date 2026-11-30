package ledger.adapter.in.replay;

import java.util.List;
import ledger.adapter.out.memory.InMemoryAccountRepository;
import ledger.application.LedgerService;
import ledger.application.port.in.LedgerEvent;
import ledger.application.port.in.LedgerEvent.Authorize;
import ledger.application.port.in.LedgerEvent.Credit;
import ledger.application.port.in.LedgerEvent.Debit;
import ledger.application.port.in.LedgerEvent.Reverse;
import ledger.application.port.in.LedgerEvent.Settle;
import ledger.domain.account.AccountId;
import ledger.domain.account.AuthorizationId;
import ledger.domain.account.EventId;
import ledger.domain.money.Currency;
import ledger.domain.money.Money;
import ledger.domain.money.Rate;
import ledger.domain.policy.InterestPolicy;
import ledger.domain.policy.OverdraftFeePolicy;
import ledger.domain.time.BusinessDay;

/** The assignment's accounts, rules and event stream (docs/SPEC.md), and a ledger wired up to replay them. */
public final class Assignment {

    public static final AccountId ACC_001 = new AccountId("ACC-001");
    public static final AccountId ACC_002 = new AccountId("ACC-002");

    public static final BusinessDay FIRST_DAY = BusinessDay.of(1);
    public static final BusinessDay LAST_DAY = BusinessDay.of(6);

    public static final OverdraftFeePolicy FEES = new OverdraftFeePolicy(aed("25.00"));
    public static final InterestPolicy INTEREST = new InterestPolicy(Rate.ofBasisPoints(4), LAST_DAY);

    private Assignment() {}

    /** A fresh ledger with both accounts open, using the given rules. */
    public static LedgerService newLedger(OverdraftFeePolicy fees, InterestPolicy interest) {
        LedgerService ledger = new LedgerService(new InMemoryAccountRepository(), fees, interest, FIRST_DAY);
        ledger.openAccount(ACC_001, Currency.AED);
        ledger.openAccount(ACC_002, Currency.BHD);
        return ledger;
    }

    public static LedgerService newLedger() {
        return newLedger(FEES, INTEREST);
    }

    /** The ten events in the order the assignment lists them. E10 is listed last but booked on Day 5. */
    public static List<LedgerEvent> eventsAsListed() {
        return List.of(
                new Credit(id("E1"), ACC_001, day(1), day(1), aed("1200.00"), 1),
                new Debit(id("E2"), ACC_001, day(1), day(1), aed("950.00")),
                new Authorize(id("E3"), ACC_001, day(2), auth("Auth-A"), aed("200.00")),
                new Credit(id("E4"), ACC_001, day(3), day(3), aed("400.00"), 1),
                new Settle(id("E5"), ACC_001, day(4), day(4), auth("Auth-A"), aed("185.00")),
                new Settle(id("E6"), ACC_001, day(4), day(4), auth("Auth-Z"), aed("180.00")),
                new Debit(id("E7"), ACC_001, day(5), day(2), aed("620.00")),
                new Authorize(id("E8"), ACC_001, day(5), auth("Auth-B"), aed("90.00")),
                new Reverse(id("E9"), ACC_001, day(6), day(2), id("E7")),
                new Credit(id("E10"), ACC_002, day(5), day(5), Money.of("10.000", Currency.BHD), 3));
    }

    private static Money aed(String amount) {
        return Money.of(amount, Currency.AED);
    }

    private static BusinessDay day(int n) {
        return BusinessDay.of(n);
    }

    private static EventId id(String value) {
        return new EventId(value);
    }

    private static AuthorizationId auth(String value) {
        return new AuthorizationId(value);
    }
}
