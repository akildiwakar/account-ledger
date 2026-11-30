package ledger.domain.account;

import java.util.List;
import java.util.Optional;
import ledger.domain.money.Money;
import ledger.domain.time.BusinessDay;

/**
 * What closing one day did to one account, and the account as it stood straight after, taken in the same
 * step so nothing can slip in between.
 *
 * @param alerts problems the close found but could not resolve (e.g. no fee schedule for the currency,
 *     interest restated after capitalization); each is reported once
 * @param closingBalance the day's balance as known at this close
 * @param available closing balance minus active holds
 * @param authorizations every authorization on the account, as it stood after the close
 */
public record DayClose(
        BusinessDay day,
        List<Entry> feesCharged,
        List<Authorization> expired,
        List<AccrualRecord> accrualsRecorded,
        Optional<Entry> interestCapitalized,
        List<Alert> alerts,
        Money closingBalance,
        Money available,
        List<Authorization> authorizations) {

    public DayClose {
        feesCharged = List.copyOf(feesCharged);
        expired = List.copyOf(expired);
        accrualsRecorded = List.copyOf(accrualsRecorded);
        alerts = List.copyOf(alerts);
        authorizations = List.copyOf(authorizations);
    }
}
