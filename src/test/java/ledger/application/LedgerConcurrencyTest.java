package ledger.application;

import static ledger.application.Fixtures.ACC;
import static ledger.application.Fixtures.aed;
import static ledger.application.Fixtures.authorize;
import static ledger.application.Fixtures.credit;
import static ledger.application.Fixtures.day;
import static ledger.application.Fixtures.debit;
import static ledger.application.Fixtures.settle;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntFunction;
import ledger.application.port.in.EventResult;
import ledger.application.port.in.LedgerEvent;
import ledger.application.port.in.Outcome;
import ledger.domain.account.AccountId;
import ledger.domain.account.EventId;
import ledger.domain.account.ReasonCode;
import ledger.domain.money.Currency;
import ledger.domain.money.Money;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;

/**
 * Many virtual threads released at the same instant against one account. Each test repeats, because a
 * race that loses once in twenty runs is still a race.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class LedgerConcurrencyTest {

    private final LedgerService ledger = Fixtures.ledgerWithAedAccount();

    // SPEC: X1, R6
    @RepeatedTest(20)
    void concurrentAuthorizationsNeverApproveMoreThanIsAvailable() throws Exception {
        ledger.submit(credit("FUND", "100.00", 1));

        List<EventResult> results = runTogether(1_000, i -> authorize("A" + i, "Auth-" + i, "1.00", 1));

        assertEquals(100, count(results, Outcome.Approved.class), "exactly 100 holds of 1.00 fit in 100.00");
        assertEquals(900, count(results, Outcome.Declined.class));
        assertEquals(aed("0.00"), ledger.available(ACC));
    }

    // SPEC: X1, X2
    @RepeatedTest(20)
    void theSameEventDeliveredConcurrentlyPostsExactlyOnce() throws Exception {
        List<EventResult> results = runTogether(64, i -> credit("E1", "100.00", 1));

        assertEquals(1, count(results, Outcome.Posted.class));
        assertEquals(63, count(results, Outcome.Duplicate.class));
        assertEquals(aed("100.00"), ledger.balance(ACC, day(1), day(1)));
    }

    // SPEC: X1, X2
    @RepeatedTest(20)
    void oneEventIdRacedWithDifferentContentsPostsExactlyOneOfThem() throws Exception {
        List<EventResult> results = runTogether(64, i -> credit("X", (i + 1) + ".00", 1));

        List<EventResult> posted = results.stream().filter(r -> r.outcome() instanceof Outcome.Posted).toList();
        assertEquals(1, posted.size());
        assertEquals(63, results.stream()
                .filter(r -> r.outcome() instanceof Outcome.Rejected rejected
                        && rejected.reason() == ReasonCode.EVENT_ID_REUSED_WITH_DIFFERENT_CONTENT)
                .count());
        LedgerEvent.Credit winner = (LedgerEvent.Credit) posted.get(0).event();
        assertEquals(winner.amount(), ledger.balance(ACC, day(1), day(1)));
    }

    // SPEC: X1, X2, X12. A retryable rejection must not free the id for different content, even under a race.
    @RepeatedTest(20)
    void aRetryableRejectionDoesNotFreeTheIdForOtherContentUnderConcurrency() throws Exception {
        ledger.submit(settle("X", "Auth-A", "10.00", 1)); // rejected, retryable

        List<EventResult> results = runTogether(64, i -> credit("X", (i + 1) + ".00", 1));

        assertTrue(results.stream().allMatch(r -> r.outcome() instanceof Outcome.Rejected rejected
                && rejected.reason() == ReasonCode.EVENT_ID_REUSED_WITH_DIFFERENT_CONTENT));
        assertEquals(aed("0.00"), ledger.balance(ACC, day(1), day(1)));
    }

    // SPEC: X1, X12. After a retryable rejection, many identical redeliveries race: exactly one posts.
    @RepeatedTest(20)
    void identicalRedeliveriesAfterARetryableRejectionPostExactlyOnce() throws Exception {
        ledger.submit(credit("FUND", "500.00", 1));
        ledger.submit(settle("S", "Auth-A", "100.00", 1)); // rejected: Auth-A doesn't exist yet (retryable)
        ledger.submit(authorize("A1", "Auth-A", "100.00", 1));

        List<EventResult> results = runTogether(64, i -> settle("S", "Auth-A", "100.00", 1));

        assertEquals(1, count(results, Outcome.Posted.class));
        assertEquals(63, results.stream()
                .filter(r -> r.outcome() instanceof Outcome.Duplicate duplicate && duplicate.original() instanceof Outcome.Posted)
                .count());
        assertEquals(aed("400.00"), ledger.balance(ACC, day(1), day(1)));
    }

    // SPEC: X1, X8
    @RepeatedTest(20)
    void anAuthorizationIsSettledOnlyOnceUnderConcurrentSettlements() throws Exception {
        ledger.submit(credit("FUND", "500.00", 1));
        ledger.submit(authorize("E3", "Auth-A", "200.00", 1));

        List<EventResult> results = runTogether(32, i -> settle("S" + i, "Auth-A", "185.00", 1));

        assertEquals(1, count(results, Outcome.Posted.class));
        assertEquals(31, results.stream()
                .filter(r -> r.outcome() instanceof Outcome.Rejected rejected
                        && rejected.reason() == ReasonCode.AUTHORIZATION_ALREADY_SETTLED)
                .count());
        assertEquals(aed("315.00"), ledger.balance(ACC, day(1), day(1)));
    }

    // SPEC: X4
    @RepeatedTest(20)
    void readersNeverSeePartOfAnEvent() throws Exception {
        AccountId bhd = new AccountId("ACC-002");
        ledger.openAccount(bhd, Currency.BHD);
        AtomicBoolean writing = new AtomicBoolean(true);
        List<Money> seen = new ArrayList<>();

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?> reader = pool.submit(() -> {
                while (writing.get()) {
                    Money balance = ledger.balance(bhd, day(1), day(1));
                    synchronized (seen) {
                        seen.add(balance);
                    }
                }
            });
            List<Future<EventResult>> writers = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                LedgerEvent event = new LedgerEvent.Credit(
                        new EventId("C" + i), bhd, day(1), day(1), Money.of("10.000", Currency.BHD), 3);
                writers.add(pool.submit(() -> ledger.submit(event)));
            }
            for (Future<EventResult> writer : writers) {
                writer.get();
            }
            writing.set(false);
            reader.get();
        }

        for (Money balance : seen) {
            assertEquals(0, balance.minor() % 10_000, "saw " + balance + ": part of a three-part credit");
        }
        assertEquals(Money.of("500.000", Currency.BHD), ledger.balance(bhd, day(1), day(1)));
    }

    // SPEC: X1
    @RepeatedTest(20)
    void closingADayWhileEventsArriveSeesAConsistentCut() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<EventResult> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<EventResult>> writers = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                LedgerEvent event = debit("D" + i, "1.00", 1);
                writers.add(pool.submit(() -> {
                    start.await();
                    return ledger.submit(event);
                }));
            }
            Future<?> closer = pool.submit(() -> {
                start.await();
                return ledger.closeDay(day(1));
            });
            start.countDown();
            closer.get();
            for (Future<EventResult> writer : writers) {
                results.add(writer.get());
            }
        }

        long onDay1 = results.stream().filter(r -> r.processedOn().equals(day(1))).count();
        long onDay2 = results.stream().filter(r -> r.processedOn().equals(day(2))).count();
        assertEquals(200, onDay1 + onDay2, "every event processed exactly once, on one day");
        assertTrue(results.stream().allMatch(r -> r.outcome() instanceof Outcome.Posted));

        // What Day 1 knew at its close is exactly the events processed on Day 1, plus its one fee if negative.
        Money day1Debits = aed("-" + onDay1 + ".00");
        Money expected = onDay1 == 0 ? day1Debits : day1Debits.minus(aed("25.00"));
        assertEquals(expected, ledger.balance(ACC, day(1), day(1)));
    }

    /** Builds {@code n} events, releases them on {@code n} virtual threads at once, and collects the results. */
    private List<EventResult> runTogether(int n, IntFunction<LedgerEvent> events)
            throws InterruptedException, ExecutionException {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<EventResult>> futures = new ArrayList<>(n);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < n; i++) {
                LedgerEvent event = events.apply(i);
                Callable<EventResult> task = () -> {
                    start.await();
                    return ledger.submit(event);
                };
                futures.add(pool.submit(task));
            }
            start.countDown();
            List<EventResult> results = new ArrayList<>(n);
            for (Future<EventResult> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }

    private static long count(List<EventResult> results, Class<? extends Outcome> type) {
        return results.stream().filter(r -> type.isInstance(r.outcome())).count();
    }
}
