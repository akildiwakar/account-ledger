package ledger.domain.account;

import java.util.Objects;
import java.util.Optional;
import ledger.domain.money.Money;
import ledger.domain.time.BusinessDay;

/**
 * A card authorization and the hold it places. Immutable: a change of state produces a new value that
 * records what ended it and when.
 *
 * <p>Lifecycle: born {@code ACTIVE} (hold placed) or {@code DECLINED} (no hold). An active one ends as
 * {@code SETTLED}, {@code EXPIRED} or {@code VOIDED}, each of which releases the hold.
 *
 * @param settledFor the settled amount, once settled
 * @param endedBy the event that settled or voided it (empty for expiry, which no event causes)
 * @param endedOn the business day it left {@code ACTIVE}
 */
public record Authorization(
        AuthorizationId id,
        EventId placedBy,
        Money hold,
        BusinessDay placedOn,
        Status status,
        Optional<Money> settledFor,
        Optional<EventId> endedBy,
        Optional<BusinessDay> endedOn) {

    public enum Status {
        ACTIVE,
        DECLINED,
        SETTLED,
        EXPIRED,
        VOIDED
    }

    public Authorization {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(placedBy, "placedBy");
        Objects.requireNonNull(hold, "hold");
        Objects.requireNonNull(placedOn, "placedOn");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(settledFor, "settledFor");
        Objects.requireNonNull(endedBy, "endedBy");
        Objects.requireNonNull(endedOn, "endedOn");
    }

    static Authorization placed(AuthorizationId id, EventId placedBy, Money hold, BusinessDay day, Status status) {
        return new Authorization(id, placedBy, hold, day, status, Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** The amount this authorization currently reserves: the hold while active, otherwise nothing. */
    public Money activeHold() {
        return status == Status.ACTIVE ? hold : Money.zero(hold.currency());
    }

    Authorization settled(Money amount, EventId by, BusinessDay day) {
        return new Authorization(id, placedBy, hold, placedOn, Status.SETTLED, Optional.of(amount), Optional.of(by), Optional.of(day));
    }

    Authorization voided(EventId by, BusinessDay day) {
        return new Authorization(id, placedBy, hold, placedOn, Status.VOIDED, settledFor, Optional.of(by), Optional.of(day));
    }

    Authorization expired(BusinessDay day) {
        return new Authorization(id, placedBy, hold, placedOn, Status.EXPIRED, settledFor, Optional.empty(), Optional.of(day));
    }
}
