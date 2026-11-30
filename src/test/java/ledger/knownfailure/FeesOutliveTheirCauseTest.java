package ledger.knownfailure;

import static ledger.adapter.in.replay.Assignment.ACC_001;
import static ledger.adapter.in.replay.Assignment.LAST_DAY;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import java.util.stream.Stream;
import ledger.adapter.in.replay.Assignment;
import ledger.adapter.in.replay.Replay;
import ledger.application.LedgerService;
import ledger.domain.account.Entry;
import ledger.domain.account.EntryKind;
import ledger.domain.money.Money;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * THIS TEST FAILS ON PURPOSE. It is excluded from the default build and runs with
 * {@code ./mvnw test -Pknown-failure}.
 *
 * <p>It states a property a customer would reasonably expect, and that this design does not have:
 * <b>an overdraft fee should only stand on a day the account was actually overdrawn.</b>
 */
@Tag("known-failure")
class FeesOutliveTheirCauseTest {

    @Test
    void noDayThatEndsInCreditCarriesAnOverdraftFee() {
        LedgerService ledger = Assignment.newLedger();
        new Replay(ledger, Assignment.eventsAsListed()).runThrough(LAST_DAY);

        List<Entry> fees = ledger.entries(ACC_001).stream().filter(e -> e.kind() == EntryKind.OVERDRAFT_FEE).toList();

        // What happens: on Day 5, E7 (a 620.00 debit worth Day 2) pushes Days 2, 4 and 5 below zero, and
        // the close charges a 25.00 fee for each. On Day 6, E9 reverses E7. With everything known at the
        // end of Day 6, those days close at 225.00, 415.00 and 390.00, all in credit, and each still
        // carries its fee. That is 75.00 charged for an overdraft that, as finally known, never happened.
        //
        // Why the design does this: E9 reverses E7 and names nothing else. No rule refunds a fee, and a
        // fee was a decision taken on what was known at the time (REJECTED.md, criterion 6). The ledger
        // is append-only, so a fee can't disappear; only a new, explicit entry could refund it.
        //
        // What it reveals: the ledger has no link from a fee back to the entries that caused it. So
        // "undo E7 and everything that followed from it" can't be expressed. Two ways out, neither taken:
        //   1. Refund automatically when a reversal leaves a fee's day in credit. ACC-001 would end at
        //      466.03, and interest would rise too, because the balances are higher. That's a product
        //      policy the assignment doesn't state.
        //   2. A fee-refund command for operations to issue, with an audit reason. Correct for production,
        //      but nothing in the stream would issue it.
        Stream<Executable> checks = fees.stream().map(fee -> () -> {
            Money dayInFinalKnowledge = ledger.balance(ACC_001, fee.valueDay(), LAST_DAY);
            assertFalse(dayInFinalKnowledge.isPositive(),
                    fee.valueDay() + " ends at " + dayInFinalKnowledge + " yet carries a " + fee.amount().negate() + " fee");
        });
        assertAll(checks);
    }
}
