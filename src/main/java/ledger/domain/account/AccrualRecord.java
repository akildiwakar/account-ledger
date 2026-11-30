package ledger.domain.account;

import ledger.domain.money.Money;
import ledger.domain.time.BusinessDay;

/**
 * One line in the interest accrual book: the accrual for a value day, or an adjustment to it recorded
 * later when that day's balance was restated. Records are only ever appended.
 *
 * @param processingDay the close that recorded it (the day it became known to the ledger)
 */
public record AccrualRecord(BusinessDay valueDay, Money amount, BusinessDay processingDay) {}
