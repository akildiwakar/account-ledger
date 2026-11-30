package ledger.domain.account;

import static ledger.domain.money.Currency.AED;
import static ledger.domain.money.Currency.BHD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import ledger.domain.account.Authorization.Status;
import ledger.domain.money.Money;
import ledger.domain.money.Rate;
import ledger.domain.policy.InterestPolicy;
import ledger.domain.policy.OverdraftFeePolicy;
import ledger.domain.time.BusinessDay;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class AccountLedgerTest {

    static final OverdraftFeePolicy FEES = new OverdraftFeePolicy(aed("25.00"));
    static final InterestPolicy INTEREST = new InterestPolicy(Rate.ofBasisPoints(4), day(6));

    static BusinessDay day(int n) {
        return BusinessDay.of(n);
    }

    static Money aed(String amount) {
        return Money.of(amount, AED);
    }

    static Money bhd(String amount) {
        return Money.of(amount, BHD);
    }

    static EventId event(String id) {
        return new EventId(id);
    }

    static AuthorizationId auth(String id) {
        return new AuthorizationId(id);
    }

    static AccountLedger aedAccount() {
        return new AccountLedger(new AccountId("ACC-001"), AED, day(1));
    }

    static List<ReasonCode> codes(DayClose close) {
        return close.alerts().stream().map(Alert::code).toList();
    }

    static void assertRejected(ReasonCode expected, Executable command) {
        LedgerRejection rejection = assertThrows(LedgerRejection.class, command);
        assertEquals(expected, rejection.reason());
    }

    @Nested
    class Balances {

        // SPEC: R3
        @Test
        void entriesAlreadyRecordedNeverChangeWhateverHappensLater() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("1200.00"), 1, day(1), day(1));
            account.debit(event("E2"), aed("950.00"), day(1), day(1));
            account.close(day(1), FEES, INTEREST);
            List<Entry> before = account.entries();

            account.debit(event("E7"), aed("620.00"), day(1), day(2)); // back-valued
            account.close(day(2), FEES, INTEREST);                    // charges a fee, restates interest
            account.reverse(event("E9"), event("E7"), day(1), day(3));
            account.close(day(3), FEES, INTEREST);

            List<Entry> after = account.entries();
            assertEquals(before, after.subList(0, before.size()), "earlier entries are untouched; only appends happened");
            assertTrue(after.size() > before.size());
        }

        // SPEC: C1
        @Test
        void aBackDatedDebitChangesAPastDayOnlyFromTheDayItIsProcessed() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("1200.00"), 1, day(1), day(1));
            account.debit(event("E2"), aed("950.00"), day(1), day(1));
            account.debit(event("E7"), aed("620.00"), day(2), day(5));

            assertEquals(aed("250.00"), account.balance(day(2), day(4)), "Day 2 as known on Day 4");
            assertEquals(aed("-370.00"), account.balance(day(2), day(5)), "Day 2 as known on Day 5");
        }

        @Test
        void debitsAreNotGatedByBalance() {
            AccountLedger account = aedAccount();
            account.debit(event("D"), aed("10.00"), day(1), day(1));
            assertEquals(aed("-10.00"), account.balance(day(1), day(1)));
        }

        // SPEC: C7 (refused) and X4
        @Test
        void aCreditInInstalmentsPostsPartsThatSumExactly() {
            AccountLedger account = new AccountLedger(new AccountId("ACC-002"), BHD, day(1));
            List<Entry> parts = account.credit(event("E10"), bhd("10.000"), 3, day(5), day(5));

            assertEquals(List.of(bhd("3.334"), bhd("3.333"), bhd("3.333")), parts.stream().map(Entry::amount).toList());
            assertEquals(bhd("10.000"), account.balance(day(5), day(5)));
        }
    }

    @Nested
    class Validation {

        // SPEC: R2 (overflow is refused when an entry is written, not discovered when a balance is read)
        @Test
        void eventsMayUseHalfTheTurnoverLimitAndClosesKeepTheRest() {
            // Turnover limit 100.00: events may use 50.00 of it, closes the remaining 50.00.
            AccountLedger account = new AccountLedger(new AccountId("ACC-001"), AED, day(1), 10_000);
            account.credit(event("C1"), aed("20.00"), 1, day(1), day(1));
            account.debit(event("D1"), aed("30.00"), day(1), day(1)); // turnover 50.00, balance -10.00

            assertRejected(ReasonCode.AMOUNT_LIMIT_EXCEEDED, () -> account.credit(event("C2"), aed("0.01"), 1, day(1), day(1)));
            assertEquals(1, account.close(day(1), FEES, INTEREST).feesCharged().size(), "the close still has room for its fee");
            assertRejected(ReasonCode.AMOUNT_LIMIT_EXCEEDED,
                    () -> account.debit(event("D2"), aed("50.01"), day(2), day(2)));
        }

        @Test
        void theDefaultLimitKeepsEveryBalanceAndRateClearOfOverflow() {
            AccountLedger account = aedAccount();
            Money overHalf = new Money(AccountLedger.DEFAULT_TURNOVER_LIMIT / 2 + 1, AED);
            assertRejected(ReasonCode.AMOUNT_LIMIT_EXCEEDED, () -> account.credit(event("C"), overHalf, 1, day(1), day(1)));
            assertEquals(Long.MAX_VALUE / 10_000, AccountLedger.DEFAULT_TURNOVER_LIMIT);
        }

        // SPEC: X3
        @Test
        void refusesAnInstalmentCountOutsideOneToOneHundred() {
            AccountLedger account = aedAccount();
            assertRejected(ReasonCode.INVALID_INSTALMENTS, () -> account.credit(event("C1"), aed("1000.00"), 101, day(1), day(1)));
            assertRejected(ReasonCode.INVALID_INSTALMENTS, () -> account.credit(event("C2"), aed("1000.00"), 0, day(1), day(1)));
        }

        // SPEC: X4
        @Test
        void aRefusedMultiPartEventRecordsNoneOfItsParts() {
            AccountLedger account = new AccountLedger(new AccountId("ACC-002"), BHD, day(1));
            assertRejected(ReasonCode.INVALID_INSTALMENTS,
                    () -> account.credit(event("E10"), bhd("0.002"), 3, day(1), day(1)));
            assertEquals(List.of(), account.entries());
        }

        // SPEC: X3
        @Test
        void refusesInvalidInstructionsWithAReasonAndPostsNothing() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("100.00"), 1, day(1), day(31));

            assertRejected(ReasonCode.NON_POSITIVE_AMOUNT, () -> account.debit(event("X1"), aed("0.00"), day(31), day(31)));
            assertRejected(ReasonCode.CURRENCY_MISMATCH, () -> account.debit(event("X2"), bhd("1.000"), day(31), day(31)));
            assertRejected(ReasonCode.FORWARD_VALUE_DATE, () -> account.debit(event("X3"), aed("1.00"), day(32), day(31)));
            assertRejected(ReasonCode.DUPLICATE_EVENT, () -> account.debit(event("E1"), aed("1.00"), day(31), day(31)));
            assertEquals(1, account.entries().size());
        }

        // SPEC: X7
        @Test
        void refusesValueDatesBeyondTheBackValueLimit() {
            AccountLedger account = aedAccount();
            account.credit(event("OK"), aed("1.00"), 1, day(2), day(32)); // exactly 30 days back
            assertRejected(ReasonCode.BACK_VALUE_REQUIRES_APPROVAL,
                    () -> account.credit(event("OLD"), aed("1.00"), 1, day(1), day(32)));
        }
    }

    @Nested
    class Authorizations {

        // SPEC: R6, C5
        @Test
        void approvesWhenAvailableStaysAtOrAboveZeroAndHoldsDoNotTouchTheLedgerBalance() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("200.00"), 1, day(1), day(1));

            AuthorizationResult result = account.authorize(event("E3"), auth("Auth-A"), aed("200.00"), day(2));

            assertEquals(Status.ACTIVE, result.authorization().status());
            assertEquals(aed("0.00"), result.availableAfter(), "exactly zero is approved");
            assertEquals(aed("200.00"), account.balance(day(2), day(2)), "ledger balance unchanged");
            assertEquals(aed("0.00"), account.available(day(2)));
        }

        // SPEC: R6
        @Test
        void declinesWhenTheHoldWouldTakeAvailableBelowZeroAndPlacesNoHold() {
            AccountLedger account = aedAccount();
            account.debit(event("E7"), aed("155.00"), day(1), day(1));

            AuthorizationResult result = account.authorize(event("E8"), auth("Auth-B"), aed("90.00"), day(5));

            assertEquals(Status.DECLINED, result.authorization().status());
            assertEquals(aed("-245.00"), result.availableAfter());
            assertEquals(aed("-155.00"), account.available(day(5)));
        }

        @Test
        void authorizationIdsAreUniqueEvenAfterADecline() {
            AccountLedger account = aedAccount();
            account.authorize(event("E1"), auth("Auth-X"), aed("1.00"), day(1));
            assertRejected(ReasonCode.DUPLICATE_AUTHORIZATION_ID,
                    () -> account.authorize(event("E2"), auth("Auth-X"), aed("1.00"), day(1)));
        }

        // SPEC: X10
        @Test
        void anUnsettledHoldExpiresAfterSevenDaysAndIsReleased() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("100.00"), 1, day(1), day(1));
            account.authorize(event("E2"), auth("Auth-A"), aed("60.00"), day(1));

            account.close(day(7), FEES, INTEREST);
            assertEquals(Status.ACTIVE, account.authorization(auth("Auth-A")).status());

            account.close(day(8), FEES, INTEREST);
            assertEquals(Status.EXPIRED, account.authorization(auth("Auth-A")).status());
            assertEquals(aed("0.00"), account.activeHolds(), "the 60.00 hold is released");
        }

        // SPEC: X10. Only an active authorization can be voided; each other state has its own reason.
        @Test
        void onlyAnActiveAuthorizationCanBeVoided() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("100.00"), 1, day(1), day(1));
            account.authorize(event("A1"), auth("Auth-Settled"), aed("10.00"), day(1));
            account.settle(event("S1"), auth("Auth-Settled"), aed("10.00"), day(1), day(1));
            account.authorize(event("A2"), auth("Auth-Declined"), aed("500.00"), day(1));
            account.authorize(event("A3"), auth("Auth-Old"), aed("10.00"), day(1));
            account.authorize(event("A4"), auth("Auth-Voided"), aed("10.00"), day(1));
            account.voidAuthorization(event("V0"), auth("Auth-Voided"), day(1));
            account.close(day(8), FEES, INTEREST); // Auth-Old expires

            assertRejected(ReasonCode.AUTHORIZATION_ALREADY_SETTLED, () -> account.voidAuthorization(event("V1"), auth("Auth-Settled"), day(9)));
            assertRejected(ReasonCode.AUTHORIZATION_DECLINED, () -> account.voidAuthorization(event("V2"), auth("Auth-Declined"), day(9)));
            assertRejected(ReasonCode.AUTHORIZATION_EXPIRED, () -> account.voidAuthorization(event("V3"), auth("Auth-Old"), day(9)));
            assertRejected(ReasonCode.AUTHORIZATION_VOIDED, () -> account.voidAuthorization(event("V4"), auth("Auth-Voided"), day(9)));
            assertRejected(ReasonCode.UNKNOWN_AUTHORIZATION, () -> account.voidAuthorization(event("V5"), auth("Nope"), day(9)));
        }

        // SPEC: X10
        @Test
        void aVoidReleasesTheHold() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("100.00"), 1, day(1), day(1));
            account.authorize(event("E2"), auth("Auth-A"), aed("60.00"), day(1));

            account.voidAuthorization(event("E3"), auth("Auth-A"), day(1));

            assertEquals(Status.VOIDED, account.authorization(auth("Auth-A")).status());
            assertEquals(aed("100.00"), account.available(day(1)));
        }
    }

    @Nested
    class Settlements {

        // SPEC: X8, X10
        @Test
        void expiredAndVoidedAuthorizationsCannotBeSettled() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("500.00"), 1, day(1), day(1));
            account.authorize(event("A1"), auth("Auth-Old"), aed("10.00"), day(1));
            account.authorize(event("A2"), auth("Auth-Void"), aed("10.00"), day(1));
            account.voidAuthorization(event("V"), auth("Auth-Void"), day(1));
            account.close(day(8), FEES, INTEREST); // Auth-Old reaches 7 days and expires

            assertRejected(ReasonCode.AUTHORIZATION_EXPIRED,
                    () -> account.settle(event("S1"), auth("Auth-Old"), aed("10.00"), day(9), day(9)));
            assertRejected(ReasonCode.AUTHORIZATION_VOIDED,
                    () -> account.settle(event("S2"), auth("Auth-Void"), aed("10.00"), day(9), day(9)));
        }

        AccountLedger accountWithHold() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("650.00"), 1, day(1), day(1));
            account.authorize(event("E3"), auth("Auth-A"), aed("200.00"), day(2));
            return account;
        }

        // SPEC: C3, X8
        @Test
        void settlingBelowTheHoldPostsTheSettledAmountAndReleasesTheRest() {
            AccountLedger account = accountWithHold();

            Entry entry = account.settle(event("E5"), auth("Auth-A"), aed("185.00"), day(4), day(4));

            assertEquals(aed("-185.00"), entry.amount());
            Authorization settled = account.authorization(auth("Auth-A"));
            assertEquals(Status.SETTLED, settled.status());
            assertEquals(Optional.of(event("E5")), settled.endedBy(), "what ended it is kept");
            assertEquals(Optional.of(day(4)), settled.endedOn());
            assertEquals(aed("465.00"), account.balance(day(4), day(4)));
            assertEquals(aed("465.00"), account.available(day(4)), "the unused 15.00 of the hold is released");
        }

        // SPEC: C4
        @Test
        void aSettlementForAnUnknownAuthorizationIsRejectedAndNoFundsLeave() {
            AccountLedger account = accountWithHold();

            assertRejected(ReasonCode.UNKNOWN_AUTHORIZATION,
                    () -> account.settle(event("E6"), auth("Auth-Z"), aed("180.00"), day(4), day(4)));
            assertEquals(aed("650.00"), account.balance(day(4), day(4)));
        }

        // SPEC: X8
        @Test
        void settlingAboveTheHoldIsRejectedAndTheHoldStays() {
            AccountLedger account = accountWithHold();

            assertRejected(ReasonCode.OVER_SETTLEMENT,
                    () -> account.settle(event("E5"), auth("Auth-A"), aed("200.01"), day(4), day(4)));
            assertEquals(Status.ACTIVE, account.authorization(auth("Auth-A")).status());
        }

        // SPEC: X1, X8
        @Test
        void anAuthorizationSettlesOnlyOnce() {
            AccountLedger account = accountWithHold();
            account.settle(event("E5"), auth("Auth-A"), aed("185.00"), day(4), day(4));

            assertRejected(ReasonCode.AUTHORIZATION_ALREADY_SETTLED,
                    () -> account.settle(event("E5b"), auth("Auth-A"), aed("10.00"), day(4), day(4)));
        }

        // SPEC: X8
        @Test
        void aDeclinedAuthorizationCannotBeSettled() {
            AccountLedger account = aedAccount();
            account.authorize(event("E8"), auth("Auth-B"), aed("90.00"), day(5));

            assertRejected(ReasonCode.AUTHORIZATION_DECLINED,
                    () -> account.settle(event("S"), auth("Auth-B"), aed("90.00"), day(5), day(5)));
        }
    }

    @Nested
    class Reversals {

        // SPEC: X9 (a refund or chargeback is its own event, tied to the authorization)
        @Test
        void aCardSettlementCannotBeReversedByAPlainReversal() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("500.00"), 1, day(1), day(1));
            account.authorize(event("E3"), auth("Auth-A"), aed("200.00"), day(1));
            account.settle(event("E5"), auth("Auth-A"), aed("185.00"), day(1), day(1));

            assertRejected(ReasonCode.CANNOT_REVERSE_A_SETTLEMENT, () -> account.reverse(event("R"), event("E5"), day(1), day(1)));
        }

        // SPEC: X9
        @Test
        void aReversalNegatesTheTargetOnItsOwnValueDay() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("1200.00"), 1, day(1), day(1));
            account.debit(event("E7"), aed("620.00"), day(2), day(5));

            account.reverse(event("E9"), event("E7"), day(2), day(6));

            assertEquals(aed("580.00"), account.balance(day(2), day(5)), "as known before the reversal");
            assertEquals(aed("1200.00"), account.balance(day(2), day(6)));
            assertEquals(3, account.entries().size(), "E1, E7 and the reversal");
        }

        // SPEC: X9
        @Test
        void reversingASplitCreditReversesEveryPart() {
            AccountLedger account = new AccountLedger(new AccountId("ACC-002"), BHD, day(1));
            account.credit(event("E10"), bhd("10.000"), 3, day(5), day(5));

            List<Entry> reversal = account.reverse(event("R"), event("E10"), day(5), day(6));

            assertEquals(3, reversal.size());
            assertTrue(account.balance(day(5), day(6)).isZero());
        }

        // SPEC: X9
        @Test
        void refusesReversalsThatCannotBeApplied() {
            AccountLedger account = aedAccount();
            account.debit(event("E7"), aed("620.00"), day(2), day(5));
            account.reverse(event("E9"), event("E7"), day(2), day(6));

            assertRejected(ReasonCode.UNKNOWN_REVERSAL_TARGET, () -> account.reverse(event("R1"), event("NOPE"), day(2), day(6)));
            assertRejected(ReasonCode.ALREADY_REVERSED, () -> account.reverse(event("R2"), event("E7"), day(2), day(6)));
            assertRejected(ReasonCode.CANNOT_REVERSE_A_REVERSAL, () -> account.reverse(event("R3"), event("E9"), day(2), day(6)));
        }

        // SPEC: X9
        @Test
        void aReversalMustUseTheValueDayOfWhatItReverses() {
            AccountLedger account = aedAccount();
            account.debit(event("E7"), aed("620.00"), day(2), day(5));
            assertRejected(ReasonCode.REVERSAL_VALUE_DATE_MISMATCH,
                    () -> account.reverse(event("E9"), event("E7"), day(3), day(6)));
        }
    }

    @Nested
    class ClosedDays {

        // SPEC: X11 (a close is planned without touching the account, then committed)
        @Test
        void aCloseThatCannotCompleteLeavesTheAccountExactlyAsItWas() {
            // A deliberately tiny turnover limit (40.00), so the close can be made to fail.
            AccountLedger account = new AccountLedger(new AccountId("ACC-001"), AED, day(1), 4_000);
            account.debit(event("D"), aed("20.00"), day(1), day(1)); // uses the events' half: 20.00

            // The day's 25.00 fee would take turnover to 45.00, past even the full 40.00.
            assertThrows(IllegalStateException.class, () -> account.close(day(1), FEES, INTEREST));

            assertEquals(1, account.entries().size(), "no fee half-posted");
            AuthorizationResult stillOpen = account.authorize(event("A"), auth("Auth-A"), aed("1.00"), day(1));
            assertEquals(Status.DECLINED, stillOpen.authorization().status(), "Day 1 was not marked closed");
        }

        // SPEC: R5, X11
        @Test
        void capitalizesAtTheFirstCloseOnOrAfterTheCapitalizationDay() {
            AccountLedger account = aedAccount();
            account.credit(event("C"), aed("465.00"), 1, day(1), day(1));
            account.close(day(5), FEES, INTEREST);

            DayClose day7 = account.close(day(7), FEES, INTEREST); // Day 6, the capitalization day, was never closed

            assertTrue(day7.interestCapitalized().isPresent());
            assertEquals(account.accruedInterest(), day7.interestCapitalized().orElseThrow().amount());
        }

        // SPEC: X3, R5
        // SPEC: X11 (R3 in the re-review: any change between plan and commit makes the plan stale)
        @Test
        void aPlanIsRefusedIfAnythingChangedAfterItWasMade() {
            AccountLedger account = aedAccount();
            account.credit(event("C"), aed("100.00"), 1, day(1), day(1));
            account.authorize(event("A"), auth("Auth-Old"), aed("10.00"), day(1));
            ClosePlan plan = account.planClose(day(8), FEES, INTEREST); // would expire Auth-Old

            account.voidAuthorization(event("V"), auth("Auth-Old"), day(8)); // touches no entry or accrual

            assertThrows(IllegalStateException.class, () -> account.commit(plan));
            assertEquals(Optional.of(event("V")), account.authorization(auth("Auth-Old")).endedBy(), "the void is kept");
        }

        // SPEC: X3, R5 (R2 in the re-review: an alert that stops being true is withdrawn)
        @Test
        void anInterestRestatementThatGoesBackToZeroIsReportedAsCleared() {
            AccountLedger account = aedAccount();
            account.credit(event("C"), aed("1000.00"), 1, day(1), day(1));
            for (int d = 1; d <= 6; d++) {
                account.close(day(d), FEES, INTEREST);
            }
            account.credit(event("LATE"), aed("10000.00"), 1, day(3), day(7));
            account.close(day(7), FEES, INTEREST); // "owed AED 16.00"
            account.reverse(event("R"), event("LATE"), day(3), day(8));

            DayClose day8 = account.close(day(8), FEES, INTEREST);

            assertEquals(List.of(ReasonCode.INTEREST_RESTATED_AFTER_CAPITALIZATION), codes(day8));
            assertTrue(day8.alerts().get(0).detail().startsWith("cleared"), day8.alerts().toString());
            assertTrue(day8.alerts().get(0).detail().contains("AED 16.00 no longer applies"), day8.alerts().toString());
        }

        @Test
        void interestRestatedUpwardAfterCapitalizationIsReportedAsOwedToTheCustomer() {
            AccountLedger account = aedAccount();
            account.credit(event("C"), aed("1000.00"), 1, day(1), day(1));
            for (int d = 1; d <= 6; d++) {
                account.close(day(d), FEES, INTEREST); // 6 x 0.40 = 2.40 capitalized on Day 6
            }
            account.credit(event("LATE"), aed("10000.00"), 1, day(3), day(7)); // Days 3 to 6 now earn 4.40 each

            DayClose day7 = account.close(day(7), FEES, INTEREST);

            assertEquals(List.of(ReasonCode.INTEREST_RESTATED_AFTER_CAPITALIZATION), codes(day7));
            assertTrue(day7.alerts().get(0).detail().contains("exceed what was capitalized by AED 16.00"), day7.alerts().toString());
        }

        @Test
        void nothingCanBeProcessedOnADayThatIsAlreadyClosed() {
            AccountLedger account = aedAccount();
            account.credit(event("E1"), aed("100.00"), 1, day(1), day(1));
            account.close(day(1), FEES, INTEREST);

            assertRejected(ReasonCode.DAY_ALREADY_CLOSED, () -> account.debit(event("E2"), aed("1.00"), day(1), day(1)));
            assertEquals(aed("100.00"), account.balance(day(1), day(1)), "Day 1's reported balance is final");
        }

        @Test
        void daysCloseInOrderAndARefusedCloseChangesNothing() {
            AccountLedger account = aedAccount();
            account.debit(event("E1"), aed("1.00"), day(1), day(1));
            account.close(day(2), FEES, INTEREST);
            int entriesBefore = account.entries().size();

            assertThrows(IllegalStateException.class, () -> account.close(day(1), FEES, INTEREST));
            assertEquals(entriesBefore, account.entries().size());
        }

        // SPEC: X3, R5
        @Test
        void interestRestatedBelowWhatWasCapitalizedIsReportedNotThrown() {
            AccountLedger account = aedAccount();
            account.credit(event("C"), aed("465.00"), 1, day(1), day(1));
            for (int d = 1; d <= 6; d++) {
                account.close(day(d), FEES, INTEREST);
            }
            account.debit(event("LATE"), aed("100.00"), day(3), day(7)); // restates Days 3 to 6 downwards

            DayClose day7 = account.close(day(7), FEES, INTEREST);

            assertEquals(List.of(ReasonCode.INTEREST_RESTATED_AFTER_CAPITALIZATION), codes(day7));
            assertTrue(day7.alerts().get(0).detail().startsWith("AED 0.16 more was capitalized"),
                    "1.14 capitalized, 0.98 now supported: " + day7.alerts());
            assertEquals(List.of(), account.close(day(8), FEES, INTEREST).alerts(), "reported once, not every day");
        }
    }

    @Nested
    class Fees {

        // SPEC: R4
        @Test
        void aLaterCloseChargesOnlyTheNewOverdrawnDay() {
            AccountLedger account = aedAccount();
            account.debit(event("D"), aed("1.00"), day(1), day(1));
            account.close(day(1), FEES, INTEREST);

            DayClose day2 = account.close(day(2), FEES, INTEREST); // Day 1 is still negative

            assertEquals(List.of(day(2)), day2.feesCharged().stream().map(Entry::valueDay).toList());
            assertEquals(2, account.entries().stream().filter(e -> e.kind() == EntryKind.OVERDRAFT_FEE).count());
        }

        // SPEC: R4
        @Test
        void chargesOnlyWhenTheClosingBalanceIsStrictlyNegative() {
            AccountLedger zero = aedAccount();
            zero.credit(event("C"), aed("10.00"), 1, day(1), day(1));
            zero.debit(event("D"), aed("10.00"), day(1), day(1));
            assertEquals(List.of(), zero.close(day(1), FEES, INTEREST).feesCharged());

            AccountLedger minus = aedAccount();
            minus.debit(event("D"), aed("0.01"), day(1), day(1));
            assertEquals(1, minus.close(day(1), FEES, INTEREST).feesCharged().size());
        }

        // SPEC: R4
        @Test
        void chargesAtMostOncePerDayEvenWhenADayIsClosedAgain() {
            AccountLedger account = aedAccount();
            account.debit(event("D"), aed("1.00"), day(1), day(1));
            account.close(day(1), FEES, INTEREST);
            assertEquals(List.of(), account.close(day(1), FEES, INTEREST).feesCharged());
        }

        // SPEC: X3
        @Test
        void anOverdrawnAccountWithoutAFeeScheduleIsReportedNotSkipped() {
            AccountLedger account = new AccountLedger(new AccountId("ACC-002"), BHD, day(1));
            account.debit(event("D"), bhd("1.000"), day(1), day(1));

            DayClose close = account.close(day(1), FEES, INTEREST);

            assertEquals(List.of(), close.feesCharged());
            assertEquals(List.of(ReasonCode.FEE_SCHEDULE_MISSING), codes(close));
            assertTrue(close.alerts().get(0).detail().contains("overdrawn on Day 1 "));
            assertEquals(List.of(), account.close(day(2), FEES, INTEREST).alerts().stream()
                    .filter(a -> a.detail().contains("on Day 1 ")).toList(), "reported once, not on every close");
        }
    }

    @Nested
    class Interest {

        // SPEC: R5
        @Test
        void accruesOnlyOnPositiveDaysAndRestatesWhenHistoryChanges() {
            AccountLedger account = aedAccount();
            account.credit(event("C"), aed("250.00"), 1, day(1), day(1));
            account.close(day(1), FEES, INTEREST);
            account.close(day(2), FEES, INTEREST);
            assertEquals(aed("0.20"), account.accruedInterest());

            account.debit(event("D"), aed("300.00"), day(2), day(3)); // Day 2 becomes -50.00, then -75.00 after its fee
            account.close(day(3), FEES, INTEREST);

            assertEquals(aed("0.10"), account.accruedInterest(), "Day 2's 0.10 is taken back; Days 2 and 3 are negative");
        }

        // SPEC: R5, C8 (refused: there is never a remainder)
        @Test
        void capitalizesExactlyTheSumOfTheAccrualsOnTheCapitalizationDay() {
            AccountLedger account = aedAccount();
            account.credit(event("C"), aed("465.00"), 1, day(1), day(1));
            for (int d = 1; d <= 5; d++) {
                assertTrue(account.close(day(d), FEES, INTEREST).interestCapitalized().isEmpty());
            }

            DayClose day6 = account.close(day(6), FEES, INTEREST);

            Money sumOfAccruals = account.accruals().stream().map(AccrualRecord::amount).reduce(aed("0"), Money::plus);
            assertEquals(aed("1.14"), sumOfAccruals, "6 days x 0.19");
            assertEquals(sumOfAccruals, day6.interestCapitalized().orElseThrow().amount());
            assertEquals(aed("466.14"), account.balance(day(6), day(6)));
            assertTrue(account.close(day(6), FEES, INTEREST).interestCapitalized().isEmpty(), "capitalizing twice adds nothing");
        }
    }
}
