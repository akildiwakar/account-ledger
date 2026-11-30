package ledger.domain.account;

import java.util.Objects;

/**
 * The ledger refused an instruction. Thrown before any state changes, so a rejected event leaves no
 * trace except its outcome.
 */
public final class LedgerRejection extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final ReasonCode reason;
    private final String detail;

    public LedgerRejection(ReasonCode reason, String detail) {
        // An expected business outcome, not a bug: no stack trace is recorded.
        super(reason + ": " + detail, null, false, false);
        this.reason = Objects.requireNonNull(reason, "reason");
        this.detail = Objects.requireNonNull(detail, "detail");
    }

    public ReasonCode reason() {
        return reason;
    }

    /** A human-readable explanation, e.g. "no authorization Auth-Z on ACC-001". */
    public String detail() {
        return detail;
    }
}
