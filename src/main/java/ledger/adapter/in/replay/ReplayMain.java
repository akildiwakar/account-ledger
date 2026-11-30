package ledger.adapter.in.replay;

import java.util.List;
import ledger.adapter.in.replay.Replay.DayRecord;
import ledger.application.LedgerService;

/** Replays the assignment's event stream and prints the per-day report. The composition root. */
public final class ReplayMain {

    private ReplayMain() {}

    public static void main(String[] args) {
        System.out.print(report());
    }

    /** The full report for the assignment, as printed. */
    public static String report() {
        LedgerService ledger = Assignment.newLedger();
        Replay replay = new Replay(ledger, Assignment.eventsAsListed());
        List<DayRecord> days = replay.runThrough(Assignment.LAST_DAY);
        return new DayReportPrinter().print(days, replay.notReplayed(), ledger);
    }
}
