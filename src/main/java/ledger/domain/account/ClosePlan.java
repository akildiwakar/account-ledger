package ledger.domain.account;

import java.util.List;
import java.util.Optional;
import ledger.domain.money.Money;
import ledger.domain.time.BusinessDay;

/**
 * Everything one account's close will do, worked out without changing the account. Produced by
 * {@link AccountLedger#planClose} and applied by {@link AccountLedger#commit}, which only appends what
 * the plan already checked. Opaque outside this package.
 */
public final class ClosePlan {

    final AccountLedger account;
    final BusinessDay day;
    final long versionWhenPlanned;
    final List<Entry> toAppend;
    final List<Entry> feesCharged;
    final List<BusinessDay> newFeeDays;
    final List<BusinessDay> newDaysWithoutSchedule;
    final List<Authorization> expired;
    final List<AccrualRecord> accrualsRecorded;
    final Optional<Entry> capitalization;
    final Money capitalizedAfter;
    final BusinessDay capitalizedThroughAfter;
    final Money restatementAfter;
    final List<Alert> alerts;
    final long turnoverAfter;

    ClosePlan(AccountLedger account, BusinessDay day, long versionWhenPlanned,
            List<Entry> toAppend, List<Entry> feesCharged, List<BusinessDay> newFeeDays,
            List<BusinessDay> newDaysWithoutSchedule, List<Authorization> expired, List<AccrualRecord> accrualsRecorded,
            Optional<Entry> capitalization, Money capitalizedAfter, BusinessDay capitalizedThroughAfter,
            Money restatementAfter, List<Alert> alerts, long turnoverAfter) {
        this.account = account;
        this.day = day;
        this.versionWhenPlanned = versionWhenPlanned;
        this.toAppend = List.copyOf(toAppend);
        this.feesCharged = List.copyOf(feesCharged);
        this.newFeeDays = List.copyOf(newFeeDays);
        this.newDaysWithoutSchedule = List.copyOf(newDaysWithoutSchedule);
        this.expired = List.copyOf(expired);
        this.accrualsRecorded = List.copyOf(accrualsRecorded);
        this.capitalization = capitalization;
        this.capitalizedAfter = capitalizedAfter;
        this.capitalizedThroughAfter = capitalizedThroughAfter;
        this.restatementAfter = restatementAfter;
        this.alerts = List.copyOf(alerts);
        this.turnoverAfter = turnoverAfter;
    }

    public BusinessDay day() {
        return day;
    }
}
