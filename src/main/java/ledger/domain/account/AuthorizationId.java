package ledger.domain.account;

import java.util.Objects;

/** A card authorization's identifier, e.g. Auth-A. Unique for ever, including declined ones. */
public record AuthorizationId(String value) {

    public AuthorizationId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("AuthorizationId can't be blank");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
