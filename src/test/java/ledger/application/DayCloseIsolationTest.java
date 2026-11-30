package ledger.application;

import static ledger.application.Fixtures.ACC;
import static ledger.application.Fixtures.aed;
import static ledger.application.Fixtures.day;
import static ledger.application.Fixtures.debit;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import ledger.adapter.out.memory.InMemoryAccountRepository;
import ledger.application.port.in.DayEnd;
import ledger.application.port.out.AccountRepository;
import ledger.domain.account.AccountId;
import ledger.domain.account.AccountLedger;
import ledger.domain.money.Currency;
import ledger.domain.money.Rate;
import ledger.domain.policy.InterestPolicy;
import ledger.domain.policy.OverdraftFeePolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * A reader that arrives while a day is being closed sees the account after the close, never part-way
 * through it.
 *
 * <p>A sleep-free concurrent isolation test. The reader is started from <i>inside</i> {@code closeDay},
 * through a repository test double, while the close holds the day gate's write side. With the gate working,
 * the reader's call can't run until the close has finished, so the test passes without depending on timing.
 * The timeout is only a safety net against a hang. Detecting a <i>broken</i> gate still depends on thread
 * scheduling: the reader would have to run during the close. {@code LedgerConcurrencyTest} covers that by
 * repetition, with the same dependency.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class DayCloseIsolationTest {

    /** Delegates to the in-memory repository, and runs a hook once when the close asks for all accounts. */
    private static final class RepositoryWithHook implements AccountRepository {
        private final InMemoryAccountRepository inner = new InMemoryAccountRepository();
        private volatile Runnable onNextAll;

        @Override
        public void add(AccountLedger account) {
            inner.add(account);
        }

        @Override
        public Optional<AccountLedger> find(AccountId account) {
            return inner.find(account);
        }

        @Override
        public List<AccountLedger> all() {
            Runnable hook = onNextAll;
            onNextAll = null;
            if (hook != null) {
                hook.run();
            }
            return inner.all();
        }
    }

    // SPEC: X11
    @Test
    void aReaderThatArrivesDuringACloseSeesOnlyTheCompletedClose() throws Exception {
        RepositoryWithHook accounts = new RepositoryWithHook();
        LedgerService ledger = new LedgerService(accounts, new OverdraftFeePolicy(aed("25.00")),
                new InterestPolicy(Rate.ofBasisPoints(4), day(6)), day(1));
        ledger.openAccount(ACC, Currency.AED);
        ledger.submit(debit("E1", "1.00", 1)); // Day 1 closes at -1.00, so its close charges a 25.00 fee

        CompletableFuture<String> seenByReader = new CompletableFuture<>();
        DayEnd end;
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            // Runs inside closeDay, after it took the gate's write side and before it changes any account.
            accounts.onNextAll = () -> pool.submit(() ->
                    seenByReader.complete(ledger.openDay() + " / " + ledger.balance(ACC, day(1), day(1))));
            end = ledger.closeDay(day(1));
        }

        // Before the close it would be "Day 1 / AED -1.00"; part-way, the fee might be missing or the day not
        // yet advanced. The reader can only see the finished close.
        assertEquals("Day 2 / AED -26.00", seenByReader.get());
        assertEquals(1, end.closes().get(ACC).feesCharged().size());
    }
}
