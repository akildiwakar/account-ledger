package ledger.application.port.in;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import ledger.domain.account.AccountId;
import ledger.domain.account.Alert;
import ledger.domain.account.DayClose;
import ledger.domain.time.BusinessDay;

/**
 * The result of closing a business day, in account-id order.
 *
 * @param closes what the close did to each account that closed
 * @param failures accounts whose close failed: nothing was changed on them. Later closes retry them, but only
 *     for value days still inside the 30-day window (a known limitation; see ADR 0006)
 */
public record DayEnd(BusinessDay day, Map<AccountId, DayClose> closes, Map<AccountId, Alert> failures) {

    public DayEnd {
        closes = Collections.unmodifiableMap(new TreeMap<>(closes));
        failures = Collections.unmodifiableMap(new TreeMap<>(failures));
    }
}
