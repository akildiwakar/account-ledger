package ledger.domain.account;

import java.util.Objects;
import ledger.domain.money.Money;
import ledger.domain.time.BusinessDay;

/**
 * One immutable line in an account's journal.
 *
 * @param amount signed: credits positive, debits negative
 * @param valueDay the day the money counts for
 * @param processingDay the business day on which the ledger processed it and recorded this entry: the
 *     day it became known to the ledger. Never earlier than the value day. For a late event this is later
 *     than the event's original booking day ({@code LedgerEvent.bookedOn}); E10 was booked on Day 5 and
 *     processed on Day 6.
 */
public record Entry(EntryKind kind, Money amount, BusinessDay valueDay, BusinessDay processingDay, Origin origin) {

    public Entry {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(valueDay, "valueDay");
        Objects.requireNonNull(processingDay, "processingDay");
        Objects.requireNonNull(origin, "origin");
        if (!kind.permits(amount)) {
            throw new IllegalArgumentException(kind + " can't carry " + amount);
        }
        if (valueDay.isAfter(processingDay)) {
            throw new IllegalArgumentException("value day " + valueDay + " is after processing day " + processingDay);
        }
    }

    /** True if this entry counts for {@code valueDay} as known on {@code knownAsOf}. */
    boolean countsFor(BusinessDay asOfValueDay, BusinessDay knownAsOf) {
        return !valueDay.isAfter(asOfValueDay) && !processingDay.isAfter(knownAsOf);
    }
}
