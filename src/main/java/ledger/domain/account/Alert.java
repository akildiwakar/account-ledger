package ledger.domain.account;

import java.util.Objects;

/** Something a day's close couldn't do or needs a person to look at. Printed among that day's errors. */
public record Alert(ReasonCode code, String detail) {

    public Alert {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(detail, "detail");
    }

    @Override
    public String toString() {
        return code + ": " + detail;
    }
}
