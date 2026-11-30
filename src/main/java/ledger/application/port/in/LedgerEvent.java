package ledger.application.port.in;

import java.util.Objects;
import ledger.domain.account.AccountId;
import ledger.domain.account.AuthorizationId;
import ledger.domain.account.EventId;
import ledger.domain.money.Money;
import ledger.domain.time.BusinessDay;

/**
 * An instruction arriving at the ledger. Every event has an id that is unique across the ledger, the
 * account it is for, and its original booking day ({@code bookedOn}): the day it says it was booked. The
 * day the ledger actually processes it (its processing day) can be later, for a late arrival. Records compare by value, so two deliveries
 * of the same event are equal and a reused id with different content is not.
 */
public sealed interface LedgerEvent {

    EventId id();

    AccountId account();

    BusinessDay bookedOn();

    record Credit(EventId id, AccountId account, BusinessDay bookedOn, BusinessDay valueDay, Money amount, int instalments)
            implements LedgerEvent {
        public Credit {
            requireCommon(id, account, bookedOn);
            Objects.requireNonNull(valueDay, "valueDay");
            Objects.requireNonNull(amount, "amount");
        }
    }

    record Debit(EventId id, AccountId account, BusinessDay bookedOn, BusinessDay valueDay, Money amount)
            implements LedgerEvent {
        public Debit {
            requireCommon(id, account, bookedOn);
            Objects.requireNonNull(valueDay, "valueDay");
            Objects.requireNonNull(amount, "amount");
        }
    }

    record Authorize(EventId id, AccountId account, BusinessDay bookedOn, AuthorizationId authorization, Money hold)
            implements LedgerEvent {
        public Authorize {
            requireCommon(id, account, bookedOn);
            Objects.requireNonNull(authorization, "authorization");
            Objects.requireNonNull(hold, "hold");
        }
    }

    record Settle(EventId id, AccountId account, BusinessDay bookedOn, BusinessDay valueDay, AuthorizationId authorization, Money amount)
            implements LedgerEvent {
        public Settle {
            requireCommon(id, account, bookedOn);
            Objects.requireNonNull(valueDay, "valueDay");
            Objects.requireNonNull(authorization, "authorization");
            Objects.requireNonNull(amount, "amount");
        }
    }

    record Reverse(EventId id, AccountId account, BusinessDay bookedOn, BusinessDay valueDay, EventId target)
            implements LedgerEvent {
        public Reverse {
            requireCommon(id, account, bookedOn);
            Objects.requireNonNull(valueDay, "valueDay");
            Objects.requireNonNull(target, "target");
        }
    }

    record VoidAuthorization(EventId id, AccountId account, BusinessDay bookedOn, AuthorizationId authorization)
            implements LedgerEvent {
        public VoidAuthorization {
            requireCommon(id, account, bookedOn);
            Objects.requireNonNull(authorization, "authorization");
        }
    }

    private static void requireCommon(EventId id, AccountId account, BusinessDay bookedOn) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(bookedOn, "bookedOn");
    }
}
