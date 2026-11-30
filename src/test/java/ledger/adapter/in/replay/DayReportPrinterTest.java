package ledger.adapter.in.replay;

import static ledger.adapter.in.replay.Assignment.ACC_001;
import static ledger.adapter.in.replay.Assignment.ACC_002;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import ledger.application.LedgerService;
import ledger.application.port.in.LedgerEvent;
import ledger.domain.account.AccountId;
import ledger.domain.account.EventId;
import ledger.domain.money.Currency;
import ledger.domain.money.Money;
import ledger.domain.time.BusinessDay;
import org.junit.jupiter.api.Test;

/** Problems found at close time must reach the printed errors, not just the data structures. */
class DayReportPrinterTest {

    // SPEC: X3
    @Test
    void anOverdrawnAccountWithoutAFeeSchedulePrintsAnError() {
        String report = replay(List.of(
                new LedgerEvent.Debit(new EventId("B1"), ACC_002, day(1), day(1), Money.of("1.000", Currency.BHD))),
                day(1));

        assertTrue(report.contains("ACC-002 FEE_SCHEDULE_MISSING: overdrawn on Day 1"), report);
    }

    // SPEC: X3, R5
    @Test
    void interestRestatedBelowWhatWasCapitalizedPrintsAnError() {
        String report = replay(List.of(
                new LedgerEvent.Credit(new EventId("C1"), ACC_001, day(1), day(1), Money.of("465.00", Currency.AED), 1),
                new LedgerEvent.Debit(new EventId("D7"), ACC_001, day(7), day(3), Money.of("100.00", Currency.AED))),
                day(7));

        assertTrue(report.contains("ACC-001 INTEREST_RESTATED_AFTER_CAPITALIZATION: AED 0.16 more was capitalized"), report);
    }

    // SPEC: X3
    @Test
    void eventsOutsideTheReplayedDaysAreListedNotDropped() {
        String report = replay(List.of(
                new LedgerEvent.Credit(new EventId("LATER"), ACC_001, day(7), day(7), Money.of("1.00", Currency.AED), 1)),
                day(6));

        assertTrue(report.contains("Events not replayed"), report);
        assertTrue(report.contains("LATER"), report);
    }

    // SPEC: R7 (the restated table only counts what was processed by its last day, accruals included)
    @Test
    void theRestatedTableIgnoresAccrualsRecordedAfterItsLastDay() {
        LedgerService ledger = Assignment.newLedger();
        Replay replay = new Replay(ledger, List.of(
                new LedgerEvent.Credit(new EventId("C1"), ACC_001, day(1), day(1), Money.of("1000.00", Currency.AED), 1)));
        var days = replay.runThrough(day(3));
        String before = new DayReportPrinter().print(days, List.of(), ledger);

        ledger.submit(new LedgerEvent.Credit(new EventId("C2"), ACC_001, day(4), day(1), Money.of("9000.00", Currency.AED), 1));
        ledger.closeDay(day(4)); // restates the accruals for Days 1 to 3

        assertEquals(before, new DayReportPrinter().print(days, List.of(), ledger));
    }

    // SPEC: R7 (R5 in the re-review: a day before an account existed isn't a failure)
    @Test
    void anAccountOpenedLaterShowsADashNotAFailureForEarlierDays() {
        LedgerService ledger = Assignment.newLedger();
        Replay replay = new Replay(ledger, List.of());
        var days = new ArrayList<>(replay.runThrough(day(1)));
        ledger.openAccount(new AccountId("ACC-NEW"), Currency.AED);
        days.addAll(replay.runThrough(day(2)));

        String row = new DayReportPrinter().print(days, List.of(), ledger).lines()
                .filter(line -> line.contains("ACC-NEW as known then")).findFirst().orElseThrow();

        assertTrue(row.matches(".*ACC-NEW as known then\\s+-\\s+0\\.00$"), row);
    }

    private static String replay(List<LedgerEvent> events, BusinessDay lastDay) {
        LedgerService ledger = Assignment.newLedger();
        Replay replay = new Replay(ledger, events);
        var days = replay.runThrough(lastDay);
        return new DayReportPrinter().print(days, replay.notReplayed(), ledger);
    }

    private static BusinessDay day(int n) {
        return BusinessDay.of(n);
    }
}
