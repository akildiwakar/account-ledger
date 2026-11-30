package ledger.domain.account;

import ledger.domain.time.BusinessDay;

/**
 * What caused an entry. Entries the ledger generates itself are a different type from entries caused by
 * incoming events, so a fee can never be mistaken for, or collide with, an event id.
 */
public sealed interface Origin {

    /** An incoming event: a credit, debit, settlement or reversal. Only credits and debits can be reversed. */
    record FromEvent(EventId eventId) implements Origin {}

    /** The overdraft fee for one value day. */
    record OverdraftFee(BusinessDay assessedFor) implements Origin {}

    /** The capitalization of accrued interest. */
    record InterestCapitalization() implements Origin {}
}
