package ledger.application.port.in;

import java.util.List;
import ledger.domain.account.Authorization;
import ledger.domain.account.Entry;
import ledger.domain.account.ReasonCode;
import ledger.domain.money.Money;

/** What the ledger did with an event. */
public sealed interface Outcome {

    /** Entries were appended (credit, debit, settlement, reversal). */
    record Posted(List<Entry> entries) implements Outcome {
        public Posted {
            entries = List.copyOf(entries);
        }
    }

    /** The authorization was approved and its hold placed. */
    record Approved(Authorization authorization, Money availableAfter) implements Outcome {}

    /** The authorization was declined: a business outcome, not an error. No hold was placed. */
    record Declined(Authorization authorization, Money availableAfter) implements Outcome {}

    /** The authorization was voided and its hold released. */
    record Voided(Authorization authorization) implements Outcome {}

    /** The event was refused. Nothing changed. Printed among the day's errors. */
    record Rejected(ReasonCode reason, String detail) implements Outcome {}

    /** The same event was delivered again. Nothing changed; this is what the first delivery produced. */
    record Duplicate(Outcome original) implements Outcome {}
}
