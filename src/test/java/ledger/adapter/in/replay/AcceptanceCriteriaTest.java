package ledger.adapter.in.replay;

import static ledger.adapter.in.replay.Assignment.ACC_001;
import static ledger.adapter.in.replay.Assignment.ACC_002;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import ledger.adapter.in.replay.Replay.DayRecord;
import ledger.application.LedgerService;
import ledger.application.port.in.EventResult;
import ledger.application.port.in.Outcome;
import ledger.domain.account.AccrualRecord;
import ledger.domain.account.Authorization;
import ledger.domain.account.DayClose;
import ledger.domain.account.Entry;
import ledger.domain.account.EntryKind;
import ledger.domain.money.Currency;
import ledger.domain.money.Money;
import ledger.domain.time.BusinessDay;
import org.junit.jupiter.api.Test;

/**
 * One test per acceptance criterion, run against the full replay. Accepted criteria assert the claim.
 * Refused criteria (REJECTED.md) assert what actually happens instead.
 */
class AcceptanceCriteriaTest {

    private final LedgerService ledger = Assignment.newLedger();
    private final Replay replay = new Replay(ledger, Assignment.eventsAsListed());

    // SPEC: C1 (accepted)
    @Test
    void c1_day2AsKnownAtTheEndOfDay5BeforeAnyFeeIsMinus370() {
        replay.runThrough(day(4));
        replay.deliverUntilDayEnds(); // E7 and E8 have arrived; Day 5 has not closed, so no fee yet

        assertEquals(aed("-370.00"), ledger.balance(ACC_001, day(2), day(5)));
    }

    // SPEC: C2 (refused)
    @Test
    void c2_refused_e7CausesThreeFeesOnDays2And4And5NotOneOnDay2() {
        List<DayRecord> days = replay.runThrough(day(6));

        List<Entry> fees = ledger.entries(ACC_001).stream().filter(e -> e.kind() == EntryKind.OVERDRAFT_FEE).toList();
        assertEquals(List.of(day(2), day(4), day(5)), fees.stream().map(Entry::valueDay).toList());
        assertEquals(fees, dayClose(days, 5).feesCharged(), "all three are charged at the Day 5 close");
    }

    // SPEC: C3 (accepted)
    @Test
    void c3_theDay4SettlementOfAuthAIsAccepted() {
        List<DayRecord> days = replay.runThrough(day(4));

        EventResult e5 = event(days, 4, "E5");
        assertEquals(aed("-185.00"), assertInstanceOf(Outcome.Posted.class, e5.outcome()).entries().get(0).amount());
    }

    // SPEC: C4 (accepted)
    @Test
    void c4_aSettlementForAnUnknownAuthorizationIsRejectedAndNoFundsLeave() {
        List<DayRecord> days = replay.runThrough(day(4));

        Outcome.Rejected e6 = assertInstanceOf(Outcome.Rejected.class, event(days, 4, "E6").outcome());
        assertEquals("UNKNOWN_AUTHORIZATION", e6.reason().name());
        assertEquals(aed("465.00"), ledger.balance(ACC_001, day(4), day(4)), "1200 - 950 + 400 - 185: no 180 debit");
    }

    // SPEC: C5 (accepted; Auth-B is declined, so the rule is shown on Auth-A)
    @Test
    void c5_aHoldReducesAvailableButNotLedgerBalance() {
        List<DayRecord> days = replay.runThrough(day(5));

        DayClose day2 = dayClose(days, 2);
        assertEquals(aed("250.00"), day2.closingBalance());
        assertEquals(aed("50.00"), day2.available(), "Auth-A's 200.00 hold");

        Outcome.Declined authB = assertInstanceOf(Outcome.Declined.class, event(days, 5, "E8").outcome());
        assertEquals(aed("-245.00"), authB.availableAfter());
        assertEquals(Authorization.Status.DECLINED, authB.authorization().status());
    }

    // SPEC: C6 (refused)
    @Test
    void c6_refused_afterE9TheDebitIsUndoneButItsFeesRemainSoBalancesStayBelowPreE7() {
        replay.runThrough(day(6));

        assertEquals(aed("225.00"), ledger.balance(ACC_001, day(2), day(6)), "pre-E7 value was 250.00");
        assertNotEquals(aed("250.00"), ledger.balance(ACC_001, day(2), day(6)));
        long fees = ledger.entries(ACC_001).stream().filter(e -> e.kind() == EntryKind.OVERDRAFT_FEE).count();
        assertEquals(3, fees, "pre-E7 there were none");
    }

    // SPEC: C7 (refused)
    @Test
    void c7_refused_theInstalmentsAre3334And3333And3333Not3334Each() {
        List<DayRecord> days = replay.runThrough(day(6)); // E10 arrives after E9, so it is processed on Day 6

        Outcome.Posted e10 = assertInstanceOf(Outcome.Posted.class, event(days, 6, "E10").outcome());
        assertEquals(List.of(bhd("3.334"), bhd("3.333"), bhd("3.333")), e10.entries().stream().map(Entry::amount).toList());
        assertEquals(bhd("10.000"), ledger.balance(ACC_002, day(5), day(6)), "3 x 3.334 would be 10.002");
    }

    // SPEC: R7, X6. Events are processed exactly in the order given; E10 arrives late.
    @Test
    void theStreamIsProcessedInTheGivenOrderAndE10ArrivesLate() {
        replay.runThrough(day(6));

        List<EventResult> log = ledger.eventLog();
        assertEquals(List.of("E1", "E2", "E3", "E4", "E5", "E6", "E7", "E8", "E9", "E10"),
                log.stream().map(r -> r.event().id().value()).toList(), "processing order = given order");

        EventResult e10 = log.get(9);
        assertEquals(day(5), e10.event().bookedOn(), "the booked day it was sent with is kept");
        assertEquals(day(6), e10.processedOn(), "processed on the day it arrived");
        assertTrue(e10.late());
        for (Entry part : assertInstanceOf(Outcome.Posted.class, e10.outcome()).entries()) {
            assertEquals(day(5), part.valueDay(), "value day kept");
            assertEquals(day(6), part.processingDay(), "processed, and known to the ledger, on Day 6");
        }
        assertEquals(bhd("0.000"), ledger.balance(ACC_002, day(5), day(5)), "Day 5 as known then: E10 hadn't arrived");
        assertEquals(bhd("10.000"), ledger.balance(ACC_002, day(5), day(6)), "Day 5 restated");
    }

    // SPEC: C8 (refused) and R5
    @Test
    void c8_refused_theCapitalizedInterestIsExactlyTheSumOfTheDailyAccrualsSoThereIsNoRemainder() {
        List<DayRecord> days = replay.runThrough(day(6));

        Money sumOfAccruals = ledger.accruals(ACC_001).stream().map(AccrualRecord::amount).reduce(aed("0"), Money::plus);
        Money capitalized = dayClose(days, 6).interestCapitalized().orElseThrow().amount();
        assertEquals(aed("0.93"), sumOfAccruals);
        assertEquals(sumOfAccruals, capitalized);
        assertEquals(aed("390.93"), ledger.balance(ACC_001, day(6), day(6)));
    }

    private static EventResult event(List<DayRecord> days, int day, String id) {
        return days.get(day - 1).events().stream().filter(r -> r.event().id().value().equals(id)).findFirst().orElseThrow();
    }

    private static DayClose dayClose(List<DayRecord> days, int day) {
        return days.get(day - 1).end().closes().get(ACC_001);
    }

    private static BusinessDay day(int n) {
        return BusinessDay.of(n);
    }

    private static Money aed(String amount) {
        return Money.of(amount, Currency.AED);
    }

    private static Money bhd(String amount) {
        return Money.of(amount, Currency.BHD);
    }
}
