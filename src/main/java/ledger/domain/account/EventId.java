package ledger.domain.account;

import java.util.Objects;

/** The identifier of an incoming event, e.g. E7. Unique across the ledger. */
public record EventId(String value) {

    public EventId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("EventId can't be blank");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
