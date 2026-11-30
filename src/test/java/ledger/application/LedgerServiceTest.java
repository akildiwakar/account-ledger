package ledger.application;

import java.util.List;
import static ledger.application.Fixtures.ACC;
import static ledger.application.Fixtures.aed;
import static ledger.application.Fixtures.credit;
import static ledger.application.Fixtures.day;
import static ledger.application.Fixtures.debit;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ledger.application.port.in.EventResult;
import ledger.application.port.in.LedgerEvent;
import ledger.application.port.in.Outcome;
import ledger.domain.account.AccountId;
import ledger.domain.account.AccountLedger;
import ledger.domain.account.AuthorizationId;
import ledger.domain.account.EntryKind;
import ledger.domain.account.EventId;
import ledger.domain.account.ReasonCode;
import ledger.domain.money.Currency;
import ledger.domain.money.Rate;
import ledger.domain.policy.InterestPolicy;
import ledger.domain.policy.OverdraftFeePolicy;
import ledger.adapter.out.memory.InMemoryAccountRepository;
import org.junit.jupiter.api.Test;

class LedgerServiceTest {

    private final LedgerService ledger = Fixtures.ledgerWithAedAccount();

    // SPEC: X2
    @Test
    void aRepeatedEventReturnsTheOriginalOutcomeAndChangesNothing() {
        EventResult first = ledger.submit(credit("E1", "100.00", 1));
        EventResult again = ledger.submit(credit("E1", "100.00", 1));

        Outcome.Duplicate duplicate = assertInstanceOf(Outcome.Duplicate.class, again.outcome());
        assertEquals(first.outcome(), duplicate.original());
        assertEquals(aed("100.00"), ledger.balance(ACC, day(1), day(1)));
    }

    // SPEC: X2
    @Test
    void anEventIdReusedForDifferentContentIsRejected() {
        ledger.submit(credit("E1", "100.00", 1));
        EventResult reused = ledger.submit(credit("E1", "999.00", 1));

        assertEquals(ReasonCode.EVENT_ID_REUSED_WITH_DIFFERENT_CONTENT, rejection(reused));
        assertEquals(aed("100.00"), ledger.balance(ACC, day(1), day(1)));
    }

    // SPEC: X3
    @Test
    void anEventForAnUnknownAccountIsRejected() {
        EventResult result = ledger.submit(new LedgerEvent.Debit(
                new EventId("E1"), new AccountId("NOPE"), day(1), day(1), aed("1.00")));
        assertEquals(ReasonCode.UNKNOWN_ACCOUNT, rejection(result));
    }

    // SPEC: X3
    @Test
    void aDomainRejectionBecomesARejectedOutcomeWithItsReason() {
        EventResult result = ledger.submit(Fixtures.settle("E6", "Auth-Z", "180.00", 1));
        assertEquals(ReasonCode.UNKNOWN_AUTHORIZATION, rejection(result));
    }

    // SPEC: X12
    @Test
    void anEventBookedOnADayNotYetOpenIsRejectedButCanBeDeliveredAgainLater() {
        assertEquals(ReasonCode.BOOKED_DAY_IN_THE_FUTURE, rejection(ledger.submit(credit("E4", "400.00", 2))));
        assertEquals(ReasonCode.EVENT_ID_REUSED_WITH_DIFFERENT_CONTENT, rejection(ledger.submit(credit("E4", "999.00", 2))),
                "the id stays bound to its first content even though that delivery was retryable");

        ledger.closeDay(day(1));
        EventResult retried = ledger.submit(credit("E4", "400.00", 2));

        assertInstanceOf(Outcome.Posted.class, retried.outcome());
    }

    // SPEC: X6
    @Test
    void aLateEventIsProcessedOnTheOpenDayKeepsItsValueDayAndIsFlagged() {
        ledger.closeDay(day(1)); // Day 2 is now open
        EventResult late = ledger.submit(credit("E1", "100.00", 1));

        assertTrue(late.late());
        assertEquals(day(2), late.processedOn());
        assertEquals(aed("0.00"), ledger.balance(ACC, day(1), day(1)), "what Day 1 knew");
        assertEquals(aed("100.00"), ledger.balance(ACC, day(1), day(2)), "Day 1 as known on Day 2");
    }

    @Test
    void closingADayOpensTheNextAndReportsEveryAccount() {
        ledger.submit(debit("E1", "1.00", 1));

        var end = ledger.closeDay(day(1));

        assertEquals(day(1), end.day());
        assertEquals(day(2), ledger.openDay());
        assertEquals(1, end.closes().get(ACC).feesCharged().size());
        assertFalse(ledger.eventLog().isEmpty());
    }

    // SPEC: X12, X2
    @Test
    void aSettlementThatArrivesBeforeItsAuthorizationPostsWhenDeliveredAgain() {
        ledger.submit(credit("FUND", "500.00", 1));
        assertEquals(ReasonCode.UNKNOWN_AUTHORIZATION, rejection(ledger.submit(Fixtures.settle("S1", "Auth-A", "100.00", 1))));

        ledger.submit(Fixtures.authorize("A1", "Auth-A", "100.00", 1));
        EventResult redelivered = ledger.submit(Fixtures.settle("S1", "Auth-A", "100.00", 1));

        assertInstanceOf(Outcome.Posted.class, redelivered.outcome());
        assertEquals(aed("400.00"), ledger.available(ACC));
    }

    // SPEC: X2, X12. An event id belongs to its first content for ever, even after a retryable rejection.
    @Test
    void anEventIdStaysTiedToItsFirstContentAfterARetryableRejection() {
        assertEquals(ReasonCode.UNKNOWN_AUTHORIZATION, rejection(ledger.submit(Fixtures.settle("X", "Auth-A", "10.00", 1))));

        EventResult reused = ledger.submit(credit("X", "999.00", 1));

        assertEquals(ReasonCode.EVENT_ID_REUSED_WITH_DIFFERENT_CONTENT, rejection(reused));
        assertEquals(aed("0.00"), ledger.balance(ACC, day(1), day(1)));

        // The original content is still retryable once its authorization exists.
        ledger.submit(credit("FUND", "100.00", 1));
        ledger.submit(Fixtures.authorize("A1", "Auth-A", "10.00", 1));
        assertInstanceOf(Outcome.Posted.class, ledger.submit(Fixtures.settle("X", "Auth-A", "10.00", 1)).outcome());
    }

    // SPEC: X12, X2. UNKNOWN_ACCOUNT is retryable: identity kept, identical content retried, other content refused.
    @Test
    void anEventForAnAccountNotYetOpenPostsWhenRedeliveredAfterTheAccountOpens() {
        AccountId later = new AccountId("ACC-LATER");
        LedgerEvent.Credit original = new LedgerEvent.Credit(new EventId("C1"), later, day(1), day(1), aed("50.00"), 1);
        assertEquals(ReasonCode.UNKNOWN_ACCOUNT, rejection(ledger.submit(original)));

        LedgerEvent.Credit conflicting = new LedgerEvent.Credit(new EventId("C1"), later, day(1), day(1), aed("60.00"), 1);
        assertEquals(ReasonCode.EVENT_ID_REUSED_WITH_DIFFERENT_CONTENT, rejection(ledger.submit(conflicting)));

        ledger.openAccount(later, Currency.AED);
        assertInstanceOf(Outcome.Posted.class, ledger.submit(original).outcome());
        assertEquals(aed("50.00"), ledger.balance(later, day(1), day(1)));
    }

    // SPEC: X12, X9. UNKNOWN_REVERSAL_TARGET is retryable: the reversal posts once its target has arrived.
    @Test
    void aReversalThatArrivesBeforeItsTargetPostsWhenRedeliveredAfterTheTarget() {
        LedgerEvent.Reverse reversal = new LedgerEvent.Reverse(new EventId("R1"), ACC, day(1), day(1), new EventId("D1"));
        assertEquals(ReasonCode.UNKNOWN_REVERSAL_TARGET, rejection(ledger.submit(reversal)));

        LedgerEvent.Reverse conflicting = new LedgerEvent.Reverse(new EventId("R1"), ACC, day(1), day(1), new EventId("OTHER"));
        assertEquals(ReasonCode.EVENT_ID_REUSED_WITH_DIFFERENT_CONTENT, rejection(ledger.submit(conflicting)));

        ledger.submit(debit("D1", "30.00", 1));
        assertInstanceOf(Outcome.Posted.class, ledger.submit(reversal).outcome());
        assertEquals(aed("0.00"), ledger.balance(ACC, day(1), day(1)));
    }

    // SPEC: X2. A final rejection is remembered: redelivery returns it unchanged.
    @Test
    void aFinalRejectionIsReturnedAsADuplicate() {
        ledger.submit(credit("FUND", "500.00", 1));
        ledger.submit(Fixtures.authorize("A1", "Auth-A", "100.00", 1));
        ledger.submit(Fixtures.settle("S1", "Auth-A", "150.00", 1)); // over the hold: final

        Outcome again = ledger.submit(Fixtures.settle("S1", "Auth-A", "150.00", 1)).outcome();

        assertInstanceOf(Outcome.Rejected.class, assertInstanceOf(Outcome.Duplicate.class, again).original());
    }

    // SPEC: X11
    @Test
    void closingADayAgainReturnsTheSameResultAndChangesNothing() {
        ledger.submit(debit("E1", "1.00", 1));
        var first = ledger.closeDay(day(1));

        int entriesAfterFirst = ledger.entries(ACC).size();

        var again = ledger.closeDay(day(1));

        assertEquals(first, again);
        assertEquals(entriesAfterFirst, ledger.entries(ACC).size(), "no second fee, nothing appended");
        assertEquals(day(2), ledger.openDay(), "the day advanced once");
        assertThrows(IllegalStateException.class, () -> ledger.closeDay(day(3)), "Day 3 isn't open yet");
    }

    // SPEC: X11 (one account's failed close doesn't stop the others)
    @Test
    void anAccountWhoseCloseFailsIsReportedAndTheOtherAccountsStillClose() {
        // ACC-TINY has a 40.00 turnover limit, so its 25.00 fee can't fit after a 20.00 debit.
        AccountId tiny = new AccountId("ACC-TINY");
        InMemoryAccountRepository accounts = new InMemoryAccountRepository();
        accounts.add(new AccountLedger(tiny, Currency.AED, day(1), 4_000));
        LedgerService ledger = new LedgerService(accounts, new OverdraftFeePolicy(aed("25.00")),
                new InterestPolicy(Rate.ofBasisPoints(4), day(6)), day(1));
        ledger.openAccount(ACC, Currency.AED);
        ledger.submit(new LedgerEvent.Debit(new EventId("T1"), tiny, day(1), day(1), aed("20.00")));
        ledger.submit(debit("E1", "1.00", 1));

        var end = ledger.closeDay(day(1));

        assertEquals(ReasonCode.CLOSE_FAILED, end.failures().get(tiny).code());
        assertEquals(1, end.closes().get(ACC).feesCharged().size(), "ACC-001 closed normally");
        assertEquals(day(2), ledger.openDay());
        assertEquals(1, ledger.entries(tiny).size(), "nothing half-applied to the failed account");
    }

    // SPEC: X11. CHARACTERIZATION of a known limitation (AMBIGUITIES 46, ADR 0006): a close only re-checks
    // value days inside the 30-day window. If an account's closes keep failing until a day leaves that
    // window, the work for that day is never done. Here the Day 1 fee can't fit the account's turnover limit,
    // so every close from Day 1 to Day 31 fails. On Day 32 the window starts at Day 2, the close succeeds,
    // and Day 1, still overdrawn, never gets its fee. Production needs unresolved close work tracked, or an
    // operator to intervene, before a day leaves the window. This test pins today's behaviour.
    @Test
    void aDayWhoseCloseKeepsFailingUntilItLeavesTheWindowIsNeverCharged() {
        AccountId stuck = new AccountId("ACC-STUCK");
        InMemoryAccountRepository accounts = new InMemoryAccountRepository();
        accounts.add(new AccountLedger(stuck, Currency.AED, day(1), 1_000)); // turnover limit 10.00; events may use 5.00
        LedgerService ledger = new LedgerService(accounts, new OverdraftFeePolicy(aed("25.00")),
                new InterestPolicy(Rate.ofBasisPoints(4), day(60)), day(1));
        ledger.submit(new LedgerEvent.Debit(new EventId("D1"), stuck, day(1), day(1), aed("1.00")));   // Day 1: -1.00
        assertEquals(ReasonCode.CLOSE_FAILED, ledger.closeDay(day(1)).failures().get(stuck).code()); // a 25.00 fee can't fit
        assertInstanceOf(Outcome.Posted.class, ledger.submit(
                new LedgerEvent.Credit(new EventId("C2"), stuck, day(2), day(2), aed("1.00"), 1)).outcome()); // Day 2+: 0.00

        for (int d = 2; d <= 31; d++) {
            assertEquals(ReasonCode.CLOSE_FAILED, ledger.closeDay(day(d)).failures().get(stuck).code(),
                    "Day " + d + ": Day 1 is still inside the window and its fee still can't fit");
        }
        var day32 = ledger.closeDay(day(32)); // the window is now Days 2..32

        assertEquals(List.of(), day32.failures().keySet().stream().toList(), "the close succeeds");
        assertEquals(List.of(), day32.closes().get(stuck).feesCharged());
        assertEquals(aed("-1.00"), ledger.balance(stuck, day(1), day(32)), "Day 1 stays overdrawn");
        assertEquals(0, ledger.entries(stuck).stream().filter(e -> e.kind() == EntryKind.OVERDRAFT_FEE).count(),
                "and its fee is never charged: the known limitation");
    }

    // SPEC: X10, through the inbound port
    @Test
    void voidingAnAuthorizationReleasesItsHold() {
        ledger.submit(credit("FUND", "100.00", 1));
        ledger.submit(Fixtures.authorize("A1", "Auth-A", "60.00", 1));

        EventResult voided = ledger.submit(new LedgerEvent.VoidAuthorization(
                new EventId("V1"), ACC, day(1), new AuthorizationId("Auth-A")));

        assertInstanceOf(Outcome.Voided.class, voided.outcome());
        assertEquals(aed("100.00"), ledger.available(ACC));
    }

    private static ReasonCode rejection(EventResult result) {
        return assertInstanceOf(Outcome.Rejected.class, result.outcome()).reason();
    }
}
