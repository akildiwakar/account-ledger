package ledger.adapter.in.replay;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import ledger.adapter.in.replay.Replay.DayRecord;
import ledger.application.port.in.EventResult;
import ledger.application.port.in.Ledger;
import ledger.application.port.in.LedgerEvent;
import ledger.application.port.in.Outcome;
import ledger.domain.account.AccountId;
import ledger.domain.account.AccrualRecord;
import ledger.domain.account.Alert;
import ledger.domain.account.Authorization;
import ledger.domain.account.DayClose;
import ledger.domain.account.Entry;
import ledger.domain.money.Money;
import ledger.domain.time.BusinessDay;

/**
 * Renders a replay as plain text: one section per day (events and their outcomes, each account at the
 * close, errors), then the history restated with everything known at the end. Deterministic: the same
 * replay always prints the same bytes.
 */
public final class DayReportPrinter {

    private static final String RULE = "=".repeat(78);

    public String print(List<DayRecord> days, List<LedgerEvent> notReplayed, Ledger ledger) {
        StringBuilder out = new StringBuilder();
        for (DayRecord day : days) {
            printDay(out, day);
        }
        if (!days.isEmpty()) {
            printRestated(out, days, ledger);
        }
        if (!notReplayed.isEmpty()) {
            out.append('\n').append("Events not replayed (booked outside the replayed days)\n");
            for (LedgerEvent event : notReplayed) {
                out.append("  ").append(describe(event)).append("  [booked ").append(event.bookedOn()).append("]\n");
            }
        }
        return out.toString();
    }

    private void printDay(StringBuilder out, DayRecord day) {
        out.append(RULE).append('\n').append(day.day()).append('\n').append(RULE).append('\n');

        out.append("Events\n");
        if (day.events().isEmpty()) {
            out.append("  none\n");
        }
        for (EventResult result : day.events()) {
            out.append("  ").append(describe(result.event()));
            out.append("\n      -> ").append(describe(result)).append('\n');
        }

        out.append("Accounts at close\n");
        for (Map.Entry<AccountId, DayClose> account : day.end().closes().entrySet()) {
            DayClose close = account.getValue();
            out.append("  ").append(account.getKey())
                    .append("  closing ledger balance ").append(close.closingBalance())
                    .append("  |  available ").append(close.available()).append('\n');
            out.append("      fees assessed: ").append(fees(close.feesCharged())).append('\n');
            out.append("      authorizations: ").append(authorizations(close.authorizations())).append('\n');
            close.interestCapitalized().ifPresent(entry ->
                    out.append("      interest capitalized: ").append(entry.amount()).append('\n'));
        }
        for (AccountId failed : day.end().failures().keySet()) {
            out.append("  ").append(failed).append("  close FAILED (see errors)\n");
        }

        List<String> errors = errors(day);
        out.append("Errors\n");
        if (errors.isEmpty()) {
            out.append("  none\n");
        }
        for (String error : errors) {
            out.append("  ").append(error).append('\n');
        }
        out.append('\n');
    }

    private void printRestated(StringBuilder out, List<DayRecord> days, Ledger ledger) {
        BusinessDay last = days.get(days.size() - 1).day();
        out.append(RULE).append('\n')
                .append("Restated history: every day's closing balance as known at the end of ").append(last).append('\n')
                .append(RULE).append('\n');

        StringBuilder header = new StringBuilder(String.format("  %-24s", ""));
        for (DayRecord day : days) {
            header.append(String.format("%10s", day.day()));
        }
        out.append(header).append('\n');

        for (AccountId account : ledger.accounts()) {
            StringBuilder known = new StringBuilder(String.format("  %-24s", account + " as known then"));
            StringBuilder restated = new StringBuilder(String.format("  %-24s", account + " restated"));
            StringBuilder accrual = new StringBuilder(String.format("  %-24s", account + " interest accrued"));
            List<AccrualRecord> accruals = ledger.accruals(account);
            Money totalAccrued = null;
            for (DayRecord day : days) {
                DayClose atClose = day.end().closes().get(account);
                Money restatedBalance = ledger.balance(account, day.day(), last);
                String knownThen = atClose != null ? atClose.closingBalance().toPlainString()
                        : day.end().failures().containsKey(account) ? "failed" : "-"; // "-": not open yet
                known.append(String.format("%10s", knownThen));
                restated.append(String.format("%10s", restatedBalance.toPlainString()));
                Money net = Money.zero(restatedBalance.currency());
                for (AccrualRecord record : accruals) {
                    // Same rule as every balance: only what was recorded by the last day counts.
                    if (record.valueDay().equals(day.day()) && !record.processingDay().isAfter(last)) {
                        net = net.plus(record.amount());
                    }
                }
                accrual.append(String.format("%10s", net.toPlainString()));
                totalAccrued = totalAccrued == null ? net : totalAccrued.plus(net);
            }
            out.append(known).append('\n').append(restated).append('\n').append(accrual)
                    .append("   total ").append(totalAccrued).append('\n');
        }

        out.append('\n').append("Final balances at the end of ").append(last).append('\n');
        for (AccountId account : ledger.accounts()) {
            out.append("  ").append(account).append("  ").append(ledger.balance(account, last, last)).append('\n');
        }
    }

    // ---------------------------------------------------------------- descriptions

    private static String describe(LedgerEvent event) {
        String prefix = String.format("%-4s %-10s %s  ", event.id(), kind(event), event.account());
        return prefix + switch (event) {
            case LedgerEvent.Credit c -> c.amount() + valueDay(c.valueDay(), c.bookedOn())
                    + (c.instalments() > 1 ? ", in " + c.instalments() + " instalments" : "");
            case LedgerEvent.Debit d -> d.amount() + valueDay(d.valueDay(), d.bookedOn());
            case LedgerEvent.Authorize a -> a.authorization() + " hold " + a.hold();
            case LedgerEvent.Settle s -> s.authorization() + " for " + s.amount() + valueDay(s.valueDay(), s.bookedOn());
            case LedgerEvent.Reverse r -> "reverses " + r.target() + valueDay(r.valueDay(), r.bookedOn());
            case LedgerEvent.VoidAuthorization v -> v.authorization().toString();
        };
    }

    private static String kind(LedgerEvent event) {
        return switch (event) {
            case LedgerEvent.Credit c -> "CREDIT";
            case LedgerEvent.Debit d -> "DEBIT";
            case LedgerEvent.Authorize a -> "AUTHORIZE";
            case LedgerEvent.Settle s -> "SETTLE";
            case LedgerEvent.Reverse r -> "REVERSE";
            case LedgerEvent.VoidAuthorization v -> "VOID";
        };
    }

    private static String valueDay(BusinessDay valueDay, BusinessDay bookedOn) {
        return valueDay.equals(bookedOn) ? ", value " + valueDay : ", value " + valueDay + " (back-valued)";
    }

    private static String describe(EventResult result) {
        String late = result.late() ? " [late: booked " + result.event().bookedOn() + ", processed " + result.processedOn() + "]" : "";
        return describe(result.outcome()) + late;
    }

    private static String describe(Outcome outcome) {
        return switch (outcome) {
            case Outcome.Posted posted -> posted.entries().size() == 1
                    ? "POSTED " + posted.entries().get(0).amount()
                    : "POSTED " + posted.entries().stream()
                            .map(e -> e.amount().toPlainString()).collect(Collectors.joining(" + "))
                            + " (" + posted.entries().get(0).amount().currency() + ")";
            case Outcome.Approved approved -> "APPROVED, available after the hold " + approved.availableAfter();
            case Outcome.Declined declined -> "DECLINED, available would have been " + declined.availableAfter();
            case Outcome.Voided voided -> "VOIDED, hold of " + voided.authorization().hold() + " released";
            case Outcome.Rejected rejected -> "REJECTED " + rejected.reason() + ": " + rejected.detail();
            case Outcome.Duplicate duplicate -> "DUPLICATE, nothing changed (first delivery: " + describe(duplicate.original()) + ")";
        };
    }

    private static String fees(List<Entry> fees) {
        if (fees.isEmpty()) {
            return "none";
        }
        return fees.stream()
                .map(fee -> fee.amount().negate() + " for " + fee.valueDay())
                .collect(Collectors.joining(", "));
    }

    private static String authorizations(List<Authorization> authorizations) {
        if (authorizations.isEmpty()) {
            return "none";
        }
        return authorizations.stream().map(DayReportPrinter::describe).collect(Collectors.joining(", "));
    }

    private static String describe(Authorization authorization) {
        String id = authorization.id() + " " + authorization.status();
        return switch (authorization.status()) {
            case ACTIVE -> id + " (holding " + authorization.hold() + ")";
            case DECLINED -> id + " (requested " + authorization.hold() + ")";
            case SETTLED -> id + " (settled " + authorization.settledFor().orElseThrow().toPlainString()
                    + " of " + authorization.hold() + ", rest released)";
            case EXPIRED, VOIDED -> id + " (hold of " + authorization.hold() + " released)";
        };
    }

    private static List<String> errors(DayRecord day) {
        List<String> errors = new ArrayList<>();
        for (EventResult result : day.events()) {
            if (result.outcome() instanceof Outcome.Rejected rejected) {
                errors.add(result.event().id() + " REJECTED " + rejected.reason() + ": " + rejected.detail());
            }
        }
        for (Map.Entry<AccountId, DayClose> account : day.end().closes().entrySet()) {
            for (Alert alert : account.getValue().alerts()) {
                errors.add(account.getKey() + " " + alert);
            }
        }
        for (Map.Entry<AccountId, Alert> failure : day.end().failures().entrySet()) {
            errors.add(failure.getKey() + " " + failure.getValue());
        }
        return errors;
    }
}
