package ledger.adapter.in.replay;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import ledger.application.port.in.DayEnd;
import ledger.application.port.in.EventResult;
import ledger.application.port.in.Ledger;
import ledger.application.port.in.LedgerEvent;
import ledger.domain.time.BusinessDay;

/**
 * Delivers an event stream to a {@link Ledger} exactly in the order given, as if the events arrived in real
 * time, and closes each business day when the stream moves past it.
 *
 * <p>Events are never reordered: sorting by original booking day would let the ledger see an event before
 * it had arrived. An event whose original booking day is earlier than the open day arrives late; the ledger
 * processes it on the open day (its processing day), keeps its original booking day and value day, and
 * flags it as late.
 */
public final class Replay {

    /** One business day: the events processed on it, in arrival order, and what its close did. */
    public record DayRecord(BusinessDay day, List<EventResult> events, DayEnd end) {}

    private final Ledger ledger;
    private final List<LedgerEvent> events;
    private final List<EventResult> processedToday = new ArrayList<>();
    private int next;

    /** @param events delivered exactly in this order */
    public Replay(Ledger ledger, List<LedgerEvent> events) {
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.events = List.copyOf(events);
    }

    /** Replays every day from the ledger's open day through {@code lastDay}. */
    public List<DayRecord> runThrough(BusinessDay lastDay) {
        List<DayRecord> days = new ArrayList<>();
        while (!ledger.openDay().isAfter(lastDay)) {
            deliverUntilDayEnds();
            days.add(closeOpenDay());
        }
        return days;
    }

    /**
     * Delivers events, in order, until the next one's original booking day is later than the open day (it hasn't
     * "arrived" yet). Returns what this call delivered; the open day stays open.
     */
    public List<EventResult> deliverUntilDayEnds() {
        BusinessDay open = ledger.openDay();
        List<EventResult> delivered = new ArrayList<>();
        while (next < events.size() && !events.get(next).bookedOn().isAfter(open)) {
            delivered.add(ledger.submit(events.get(next)));
            next++;
        }
        processedToday.addAll(delivered);
        return delivered;
    }

    /** Closes the open day and records the events processed on it and what the close did. */
    public DayRecord closeOpenDay() {
        BusinessDay day = ledger.openDay();
        DayRecord record = new DayRecord(day, List.copyOf(processedToday), ledger.closeDay(day));
        processedToday.clear();
        return record;
    }

    /** Events not yet delivered, because the stream had not reached them by the last replayed day. */
    public List<LedgerEvent> notReplayed() {
        return List.copyOf(events.subList(next, events.size()));
    }
}
