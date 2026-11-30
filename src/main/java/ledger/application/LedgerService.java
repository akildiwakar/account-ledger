package ledger.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;
import ledger.application.port.in.DayEnd;
import ledger.application.port.in.EventResult;
import ledger.application.port.in.Ledger;
import ledger.application.port.in.LedgerEvent;
import ledger.application.port.in.LedgerEvent.Authorize;
import ledger.application.port.in.LedgerEvent.Credit;
import ledger.application.port.in.LedgerEvent.Debit;
import ledger.application.port.in.LedgerEvent.Reverse;
import ledger.application.port.in.LedgerEvent.Settle;
import ledger.application.port.in.LedgerEvent.VoidAuthorization;
import ledger.application.port.in.Outcome;
import ledger.application.port.out.AccountRepository;
import ledger.domain.account.AccountId;
import ledger.domain.account.AccountLedger;
import ledger.domain.account.AccrualRecord;
import ledger.domain.account.Alert;
import ledger.domain.account.Authorization;
import ledger.domain.account.AuthorizationResult;
import ledger.domain.account.ClosePlan;
import ledger.domain.account.DayClose;
import ledger.domain.account.Entry;
import ledger.domain.account.EventId;
import ledger.domain.account.LedgerRejection;
import ledger.domain.account.ReasonCode;
import ledger.domain.money.Currency;
import ledger.domain.money.Money;
import ledger.domain.policy.InterestPolicy;
import ledger.domain.policy.OverdraftFeePolicy;
import ledger.domain.time.BusinessDay;

/**
 * The ledger's use cases, safe under concurrent calls (docs/adr/0003).
 *
 * <p>Three mechanisms, always taken in this order:
 *
 * <ol>
 *   <li><b>Day gate</b> (read-write lock). Every submit and every account query holds the read side for its
 *       whole duration; closing a day holds the write side. No event straddles a close, and the close sees
 *       a consistent cut of every account. ({@link #accounts()} and {@link #eventLog()} don't need the gate:
 *       the account list is a concurrent map and the log is copied under its own monitor.)
 *   <li><b>Event identity, then event claims.</b> An event id is tied to the content it first arrived with,
 *       for good: the same id with different content is always rejected. Separately, the first delivery
 *       claims the id for processing; a concurrent or later delivery of the same event waits for that
 *       result and returns it as a duplicate. A retryable rejection (something the event depends on
 *       hasn't arrived yet) releases the processing claim, never the identity, so a redelivery of the
 *       same content is evaluated again.
 *   <li><b>Account lock</b> (one per account). The decision and the append happen under it, so "check
 *       available, then place the hold" is one step. Different accounts proceed in parallel.
 * </ol>
 *
 * The close needs no account locks: every path into an aggregate holds the gate's read side, and the close
 * holds the write side, which excludes all of them. While it runs, no other thread is inside any aggregate.
 */
public final class LedgerService implements Ledger {

    private final AccountRepository accounts;
    private final OverdraftFeePolicy fees;
    private final InterestPolicy interest;

    private final ReentrantReadWriteLock dayGate = new ReentrantReadWriteLock();
    /** The content each event id first arrived with. Never removed: an id can't be reused for other content. */
    private final ConcurrentHashMap<EventId, LedgerEvent> identities = new ConcurrentHashMap<>();

    /** Processing state per event id. A retryable rejection releases its claim so the event can be retried. */
    private final ConcurrentHashMap<EventId, Claim> claims = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<AccountId, Lock> accountLocks = new ConcurrentHashMap<>();

    /** Append-only. Guarded by its own monitor. */
    private final List<EventResult> eventLog = new ArrayList<>();

    /** Every day closed so far, so that closing a day again returns the same result. Guarded by the gate. */
    private final Map<BusinessDay, DayEnd> closedDays = new TreeMap<>();

    /** Written only under the gate's write side; read under its read side. */
    private BusinessDay openDay;

    private record Claim(CompletableFuture<EventResult> result) {}

    public LedgerService(AccountRepository accounts, OverdraftFeePolicy fees, InterestPolicy interest, BusinessDay firstDay) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.fees = Objects.requireNonNull(fees, "fees");
        this.interest = Objects.requireNonNull(interest, "interest");
        this.openDay = Objects.requireNonNull(firstDay, "firstDay");
    }

    @Override
    public void openAccount(AccountId account, Currency currency) {
        dayGate.readLock().lock();
        try {
            accounts.add(new AccountLedger(account, currency, openDay));
        } finally {
            dayGate.readLock().unlock();
        }
    }

    @Override
    public EventResult submit(LedgerEvent event) {
        Objects.requireNonNull(event, "event");
        dayGate.readLock().lock();
        try {
            BusinessDay today = openDay;
            LedgerEvent firstSeen = identities.putIfAbsent(event.id(), event);
            if (firstSeen != null && !firstSeen.equals(event)) {
                return log(event, rejected(ReasonCode.EVENT_ID_REUSED_WITH_DIFFERENT_CONTENT,
                        event.id() + " was already used for a different event"), today);
            }
            if (event.bookedOn().isAfter(today)) {
                // Not claimed: the same event may be delivered again once its day is open.
                return log(event, rejected(ReasonCode.BOOKED_DAY_IN_THE_FUTURE,
                        event.id() + " is booked on " + event.bookedOn() + " but the open day is " + today), today);
            }
            while (true) {
                Claim mine = new Claim(new CompletableFuture<>());
                Claim earlier = claims.putIfAbsent(event.id(), mine);
                if (earlier == null) {
                    return processClaimed(event, mine, today);
                }
                EventResult original; // same content guaranteed: identity was checked above
                try {
                    original = earlier.result().join(); // waits if the first delivery is still in flight
                } catch (CompletionException firstDeliveryFailed) {
                    continue; // its claim was released; try to claim the event ourselves
                }
                if (isRetryable(original.outcome())) {
                    continue; // the claim was released; evaluate this delivery afresh
                }
                return log(event, new Outcome.Duplicate(original.outcome()), today);
            }
        } finally {
            dayGate.readLock().unlock();
        }
    }

    /**
     * Each account's close is planned first, without changing it, then committed. If an account's plan
     * fails, that account is left exactly as it was and reported in {@link DayEnd#failures()}. The other
     * accounts still close, and the day still advances. Later closes retry the failed account, re-checking
     * every value day still inside the 30-day window. Work for a day that leaves the window while the
     * account keeps failing is never done (a known limitation; see ADR 0006).
     */
    @Override
    public DayEnd closeDay(BusinessDay day) {
        Objects.requireNonNull(day, "day");
        dayGate.writeLock().lock();
        try {
            if (day.isBefore(openDay)) {
                DayEnd earlier = closedDays.get(day);
                if (earlier == null) {
                    throw new IllegalStateException(day + " was before this ledger's first day");
                }
                return earlier;
            }
            if (day.isAfter(openDay)) {
                throw new IllegalStateException(day + " can't be closed: the open day is " + openDay);
            }
            Map<AccountId, DayClose> closes = new TreeMap<>();
            Map<AccountId, Alert> failures = new TreeMap<>();
            for (AccountLedger account : accounts.all()) {
                ClosePlan plan;
                try {
                    plan = account.planClose(day, fees, interest);
                } catch (RuntimeException failure) {
                    failures.put(account.id(), new Alert(ReasonCode.CLOSE_FAILED, "could not close " + day + " ("
                            + failure.getMessage() + "); nothing was changed; later closes retry it, but only for value days"
                            + " still inside the 30-day window"));
                    continue;
                }
                closes.put(account.id(), account.commit(plan));
            }
            DayEnd end = new DayEnd(day, closes, failures);
            closedDays.put(day, end);
            openDay = day.next();
            return end;
        } finally {
            dayGate.writeLock().unlock();
        }
    }

    @Override
    public BusinessDay openDay() {
        dayGate.readLock().lock();
        try {
            return openDay;
        } finally {
            dayGate.readLock().unlock();
        }
    }

    @Override
    public List<AccountId> accounts() {
        return accounts.all().stream().map(AccountLedger::id).toList();
    }

    @Override
    public Money balance(AccountId account, BusinessDay valueDay, BusinessDay knownAsOf) {
        return read(account, ledger -> ledger.balance(valueDay, knownAsOf));
    }

    @Override
    public Money available(AccountId account) {
        return read(account, ledger -> ledger.available(openDay));
    }

    @Override
    public List<Authorization> authorizations(AccountId account) {
        return read(account, AccountLedger::authorizations);
    }

    @Override
    public List<Entry> entries(AccountId account) {
        return read(account, AccountLedger::entries);
    }

    @Override
    public List<AccrualRecord> accruals(AccountId account) {
        return read(account, AccountLedger::accruals);
    }

    @Override
    public List<EventResult> eventLog() {
        synchronized (eventLog) {
            return List.copyOf(eventLog);
        }
    }

    // ---------------------------------------------------------------- internals

    private EventResult processClaimed(LedgerEvent event, Claim mine, BusinessDay today) {
        EventResult result;
        try {
            result = process(event, today);
        } catch (RuntimeException | Error failure) {
            // Nothing was applied (the aggregate validates before it changes anything), so release the
            // claim and let a retry run.
            claims.remove(event.id(), mine);
            mine.result().completeExceptionally(failure);
            throw failure;
        }
        if (isRetryable(result.outcome())) {
            claims.remove(event.id(), mine); // depends on something that may still arrive: don't remember it
        }
        mine.result().complete(result);
        return result;
    }

    private static boolean isRetryable(Outcome outcome) {
        return outcome instanceof Outcome.Rejected rejected && rejected.reason().retryable();
    }

    private EventResult process(LedgerEvent event, BusinessDay today) {
        AccountLedger account = accounts.find(event.account()).orElse(null);
        if (account == null) {
            return log(event, rejected(ReasonCode.UNKNOWN_ACCOUNT, "no account " + event.account()), today);
        }
        Lock lock = lockOf(event.account());
        lock.lock();
        try {
            return log(event, apply(account, event, today), today);
        } finally {
            lock.unlock();
        }
    }

    private static Outcome apply(AccountLedger account, LedgerEvent event, BusinessDay today) {
        try {
            return switch (event) {
                case Credit c -> new Outcome.Posted(account.credit(c.id(), c.amount(), c.instalments(), c.valueDay(), today));
                case Debit d -> new Outcome.Posted(List.of(account.debit(d.id(), d.amount(), d.valueDay(), today)));
                case Authorize a -> decided(account.authorize(a.id(), a.authorization(), a.hold(), today));
                case Settle s -> new Outcome.Posted(
                        List.of(account.settle(s.id(), s.authorization(), s.amount(), s.valueDay(), today)));
                case Reverse r -> new Outcome.Posted(account.reverse(r.id(), r.target(), r.valueDay(), today));
                case VoidAuthorization v -> {
                    account.voidAuthorization(v.id(), v.authorization(), today);
                    yield new Outcome.Voided(account.authorization(v.authorization()));
                }
            };
        } catch (LedgerRejection rejection) {
            return rejected(rejection.reason(), rejection.detail());
        }
    }

    private static Outcome decided(AuthorizationResult result) {
        return result.authorization().status() == Authorization.Status.ACTIVE
                ? new Outcome.Approved(result.authorization(), result.availableAfter())
                : new Outcome.Declined(result.authorization(), result.availableAfter());
    }

    private EventResult log(LedgerEvent event, Outcome outcome, BusinessDay today) {
        boolean late = event.bookedOn().isBefore(today);
        synchronized (eventLog) {
            EventResult result = new EventResult(event, outcome, today, late, eventLog.size() + 1L);
            eventLog.add(result);
            return result;
        }
    }

    private <T> T read(AccountId accountId, Function<AccountLedger, T> query) {
        dayGate.readLock().lock();
        try {
            AccountLedger account = accounts.find(accountId)
                    .orElseThrow(() -> new IllegalArgumentException("no account " + accountId));
            Lock lock = lockOf(accountId);
            lock.lock();
            try {
                return query.apply(account);
            } finally {
                lock.unlock();
            }
        } finally {
            dayGate.readLock().unlock();
        }
    }

    private Lock lockOf(AccountId account) {
        return accountLocks.computeIfAbsent(account, id -> new ReentrantLock());
    }

    private static Outcome rejected(ReasonCode reason, String detail) {
        return new Outcome.Rejected(reason, detail);
    }
}
