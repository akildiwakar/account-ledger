package ledger.domain.policy;

import java.util.Objects;
import java.util.Optional;
import ledger.domain.money.Currency;
import ledger.domain.money.Money;

/** One flat fee per overdrawn day, in one currency. Accounts in other currencies have no fee schedule. */
public record OverdraftFeePolicy(Money fee) {

    public OverdraftFeePolicy {
        Objects.requireNonNull(fee, "fee");
        if (!fee.isPositive()) {
            throw new IllegalArgumentException("fee must be positive: " + fee);
        }
    }

    /** Overdrawn means strictly negative: a balance of exactly zero is not charged. */
    public boolean isOverdrawn(Money closingBalance) {
        return closingBalance.isNegative();
    }

    public Optional<Money> feeFor(Currency currency) {
        return fee.currency() == currency ? Optional.of(fee) : Optional.empty();
    }
}
