package ledger.application.port.in;

import ledger.domain.time.BusinessDay;

/**
 * One processed event, as recorded in the ledger's append-only event log.
 *
 * @param processedOn the business day that was open when the event was processed
 * @param late true if the event's original booking day is earlier than its processing day
 * @param sequence the order in which events were processed, ledger-wide
 */
public record EventResult(LedgerEvent event, Outcome outcome, BusinessDay processedOn, boolean late, long sequence) {}
