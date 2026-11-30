package ledger.application;

import ledger.adapter.out.memory.InMemoryAccountRepository;
import ledger.application.port.in.LedgerEvent;
import ledger.domain.account.AccountId;
import ledger.domain.account.AuthorizationId;
import ledger.domain.account.EventId;
import ledger.domain.money.Currency;
import ledger.domain.money.Money;
import ledger.domain.money.Rate;
import ledger.domain.policy.InterestPolicy;
import ledger.domain.policy.OverdraftFeePolicy;
import ledger.domain.time.BusinessDay;

/** Small builders shared by the application tests. */
final class Fixtures {

    static final AccountId ACC = new AccountId("ACC-001");

    private Fixtures() {}

    static LedgerService ledgerWithAedAccount() {
        LedgerService ledger = new LedgerService(
                new InMemoryAccountRepository(),
                new OverdraftFeePolicy(aed("25.00")),
                new InterestPolicy(Rate.ofBasisPoints(4), day(6)),
                day(1));
        ledger.openAccount(ACC, Currency.AED);
        return ledger;
    }

    static BusinessDay day(int n) {
        return BusinessDay.of(n);
    }

    static Money aed(String amount) {
        return Money.of(amount, Currency.AED);
    }

    static LedgerEvent.Credit credit(String id, String amount, int day) {
        return new LedgerEvent.Credit(new EventId(id), ACC, day(day), day(day), aed(amount), 1);
    }

    static LedgerEvent.Debit debit(String id, String amount, int day) {
        return new LedgerEvent.Debit(new EventId(id), ACC, day(day), day(day), aed(amount));
    }

    static LedgerEvent.Authorize authorize(String id, String authorization, String hold, int day) {
        return new LedgerEvent.Authorize(new EventId(id), ACC, day(day), new AuthorizationId(authorization), aed(hold));
    }

    static LedgerEvent.Settle settle(String id, String authorization, String amount, int day) {
        return new LedgerEvent.Settle(new EventId(id), ACC, day(day), day(day), new AuthorizationId(authorization), aed(amount));
    }
}
