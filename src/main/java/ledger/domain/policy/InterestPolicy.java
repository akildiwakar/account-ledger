package ledger.domain.policy;

import java.util.Objects;
import ledger.domain.money.Money;
import ledger.domain.money.Rate;
import ledger.domain.time.BusinessDay;

/** A daily rate on positive closing balances, capitalized once, at the first close on or after a fixed day. */
public record InterestPolicy(Rate dailyRate, BusinessDay capitalizationDay) {

    public InterestPolicy {
        Objects.requireNonNull(dailyRate, "dailyRate");
        Objects.requireNonNull(capitalizationDay, "capitalizationDay");
    }

    /** The day's accrual: the rate applied to a positive balance, rounded once; nothing otherwise. */
    public Money dailyAccrual(Money closingBalance) {
        return closingBalance.isPositive() ? dailyRate.applyTo(closingBalance) : Money.zero(closingBalance.currency());
    }
}
