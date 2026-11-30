package ledger.domain.account;

/**
 * Why an event was refused, or what a close couldn't do. Every one is printed (nothing fails silently).
 *
 * <p>A <b>retryable</b> rejection depends on something that may arrive later (an account, an authorization,
 * a reversal's target, the event's booking day). Redelivering the same event re-evaluates it. Any other
 * rejection is final: redelivering returns the original outcome.
 */
public enum ReasonCode {
    NON_POSITIVE_AMOUNT,
    CURRENCY_MISMATCH,
    FORWARD_VALUE_DATE,
    VALUE_DATE_BEFORE_ACCOUNT_OPENED,
    BACK_VALUE_REQUIRES_APPROVAL,
    DUPLICATE_EVENT,
    DUPLICATE_AUTHORIZATION_ID,
    UNKNOWN_AUTHORIZATION,
    AUTHORIZATION_DECLINED,
    AUTHORIZATION_ALREADY_SETTLED,
    AUTHORIZATION_EXPIRED,
    AUTHORIZATION_VOIDED,
    OVER_SETTLEMENT,
    SETTLEMENT_BEFORE_AUTHORIZATION,
    UNKNOWN_REVERSAL_TARGET,
    ALREADY_REVERSED,
    CANNOT_REVERSE_A_REVERSAL,
    REVERSAL_VALUE_DATE_MISMATCH,
    UNKNOWN_ACCOUNT,
    EVENT_ID_REUSED_WITH_DIFFERENT_CONTENT,
    BOOKED_DAY_IN_THE_FUTURE,
    DAY_ALREADY_CLOSED,
    INTEREST_RESTATED_AFTER_CAPITALIZATION,
    INVALID_INSTALMENTS,
    AMOUNT_LIMIT_EXCEEDED,
    CANNOT_REVERSE_A_SETTLEMENT,
    FEE_SCHEDULE_MISSING,
    CLOSE_FAILED;

    public boolean retryable() {
        return switch (this) {
            case UNKNOWN_ACCOUNT, UNKNOWN_AUTHORIZATION, UNKNOWN_REVERSAL_TARGET, BOOKED_DAY_IN_THE_FUTURE -> true;
            default -> false;
        };
    }
}
