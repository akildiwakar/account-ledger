package ledger.application.port.in;

import java.util.List;
import ledger.domain.account.AccountId;
import ledger.domain.account.AccrualRecord;
import ledger.domain.account.Authorization;
import ledger.domain.account.Entry;
import ledger.domain.money.Currency;
import ledger.domain.money.Money;
import ledger.domain.time.BusinessDay;

/**
 * The ledger's inbound port: what the replay command and the tests drive. Safe to call from many
 * threads at once.
 */
public interface Ledger {

    /** Opens an empty account on the current business day. */
    void openAccount(AccountId account, Currency currency);

    /**
     * Processes one event. Idempotent by event id: delivering the same event again returns
     * {@link Outcome.Duplicate} and changes nothing.
     */
    EventResult submit(LedgerEvent event);

    /**
     * Closes {@code day} for every account (fees, holds, interest) and opens the next day. Idempotent:
     * closing a day that is already closed returns its original result and changes nothing.
     *
     * @throws IllegalStateException if {@code day} is later than the open day
     */
    DayEnd closeDay(BusinessDay day);

    BusinessDay openDay();

    List<AccountId> accounts();

    /** Closing balance of {@code valueDay} as known at the end of {@code knownAsOf}. */
    Money balance(AccountId account, BusinessDay valueDay, BusinessDay knownAsOf);

    /** Ledger balance as of the open day minus active holds. */
    Money available(AccountId account);

    List<Authorization> authorizations(AccountId account);

    List<Entry> entries(AccountId account);

    /** The account's interest accrual book: every accrual and adjustment, in the order recorded. */
    List<AccrualRecord> accruals(AccountId account);

    /** Every event processed so far, in processing order. */
    List<EventResult> eventLog();
}
