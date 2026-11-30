package ledger.domain.account;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import ledger.domain.account.Authorization.Status;
import ledger.domain.account.Origin.FromEvent;
import ledger.domain.account.Origin.InterestCapitalization;
import ledger.domain.account.Origin.OverdraftFee;
import ledger.domain.money.Currency;
import ledger.domain.money.Money;
import ledger.domain.policy.InterestPolicy;
import ledger.domain.policy.OverdraftFeePolicy;
import ledger.domain.time.BusinessDay;

/**
 * Everything one account needs to make its decisions: its journal of entries, its authorizations and
 * holds, the days it has been charged a fee, and its interest accrual book. This is the aggregate and
 * the unit of consistency (docs/adr/0005).
 *
 * <p>Not thread-safe by design: the application layer gives each account a single writer.
 *
 * <p>Every command validates completely before it changes anything, then appends. A rejected command
 * throws {@link LedgerRejection} and leaves no trace. Nothing is ever updated or removed from the journal.
 * These guarantees cover validation failures, not crashes: state lives in memory only (ADR 0006).
 */
public final class AccountLedger {

    /** Value dates further back than this many days need approval. See NUMBERS.md. */
    public static final int MAX_BACK_VALUE_DAYS = 30;

    /** An authorization still active this many days after it was placed expires at that day's close. */
    public static final int AUTHORIZATION_EXPIRY_DAYS = 7;

    /** A credit can be split into at most this many instalments. See NUMBERS.md. */
    public static final int MAX_INSTALMENTS = 100;

    /**
     * Default limit on an account's <b>lifetime turnover</b>: the sum of the absolute values of every entry
     * it has ever had, in minor units. Every balance is a sum of some of those entries, so no balance can
     * exceed it, and there is room to apply any rate up to 100% (10,000 bp) without overflowing a
     * {@code long}. It is turnover, not balance: it never goes down (until compaction, which this core
     * doesn't do). See NUMBERS.md.
     *
     * <p>Incoming events may use only half of the limit; the other half is reserved for the fees and
     * interest that closes must append, so closes keep working after events are refused. The reserve is
     * finite: if closes use it up, the close fails and is reported ({@code CLOSE_FAILED}).
     */
    public static final long DEFAULT_TURNOVER_LIMIT = Long.MAX_VALUE / 10_000;

    private final AccountId id;
    private final Currency currency;
    private final BusinessDay openedOn;
    private final long turnoverLimit;

    private final List<Entry> entries = new ArrayList<>();
    private final Set<EventId> handledEvents = new HashSet<>();
    private final Set<EventId> reversedEvents = new HashSet<>();
    private final Map<AuthorizationId, Authorization> authorizations = new LinkedHashMap<>();
    private final Set<BusinessDay> feeDays = new HashSet<>();
    private final Set<BusinessDay> daysWithoutScheduleReported = new HashSet<>();
    private final List<AccrualRecord> accruals = new ArrayList<>();
    private long turnover;
    private long version;
    private Money capitalized;
    private BusinessDay capitalizedThrough;
    private Money reportedRestatement;
    private BusinessDay lastClosed;

    public AccountLedger(AccountId id, Currency currency, BusinessDay openedOn) {
        this(id, currency, openedOn, DEFAULT_TURNOVER_LIMIT);
    }

    /** @param turnoverLimit lifetime turnover limit in minor units; events may use half of it */
    public AccountLedger(AccountId id, Currency currency, BusinessDay openedOn, long turnoverLimit) {
        if (turnoverLimit < 2 || turnoverLimit > DEFAULT_TURNOVER_LIMIT) {
            throw new IllegalArgumentException("turnover limit must be between 2 and " + DEFAULT_TURNOVER_LIMIT);
        }
        this.turnoverLimit = turnoverLimit;
        this.id = Objects.requireNonNull(id, "id");
        this.currency = Objects.requireNonNull(currency, "currency");
        this.openedOn = Objects.requireNonNull(openedOn, "openedOn");
        this.capitalized = Money.zero(currency);
        this.reportedRestatement = Money.zero(currency);
    }

    // ---------------------------------------------------------------- queries

    public AccountId id() {
        return id;
    }

    public Currency currency() {
        return currency;
    }

    /**
     * The closing balance of {@code valueDay} as the ledger knew it at the end of {@code knownAsOf}: the
     * sum of entries worth that day or earlier and processed by then. Every balance in the system comes from
     * here.
     */
    public Money balance(BusinessDay valueDay, BusinessDay knownAsOf) {
        return balance(valueDay, knownAsOf, List.of());
    }

    public Money activeHolds() {
        Money total = Money.zero(currency);
        for (Authorization authorization : authorizations.values()) {
            total = total.plus(authorization.activeHold());
        }
        return total;
    }

    /** Ledger balance as of today minus active holds. */
    public Money available(BusinessDay today) {
        return balance(today, today).minus(activeHolds());
    }

    public List<Entry> entries() {
        return List.copyOf(entries);
    }

    public List<Authorization> authorizations() {
        return List.copyOf(authorizations.values());
    }

    public Authorization authorization(AuthorizationId authorizationId) {
        Authorization authorization = authorizations.get(authorizationId);
        if (authorization == null) {
            throw new IllegalArgumentException("no authorization " + authorizationId + " on " + id);
        }
        return authorization;
    }

    public List<AccrualRecord> accruals() {
        return List.copyOf(accruals);
    }

    /** Sum of every accrual record so far, adjustments included. */
    public Money accruedInterest() {
        Money total = Money.zero(currency);
        for (AccrualRecord accrual : accruals) {
            total = total.plus(accrual.amount());
        }
        return total;
    }

    // ---------------------------------------------------------------- commands

    /** Credits {@code amount}, posted as {@code instalments} parts that sum to it exactly. */
    public List<Entry> credit(EventId eventId, Money amount, int instalments, BusinessDay valueDay, BusinessDay today) {
        requireOpen(today);
        requireNewEvent(eventId);
        requirePositive(amount);
        requireValueDay(valueDay, today);
        if (instalments < 1 || instalments > MAX_INSTALMENTS) {
            throw new LedgerRejection(ReasonCode.INVALID_INSTALMENTS,
                    "instalments must be between 1 and " + MAX_INSTALMENTS + ", was " + instalments);
        }
        List<Money> parts;
        try {
            parts = amount.splitEvenly(instalments);
        } catch (IllegalArgumentException e) {
            throw new LedgerRejection(ReasonCode.INVALID_INSTALMENTS, e.getMessage());
        }
        List<Entry> posted = new ArrayList<>(parts.size());
        for (Money part : parts) {
            posted.add(new Entry(EntryKind.CREDIT, part, valueDay, today, new FromEvent(eventId)));
        }
        return append(eventId, posted);
    }

    /** Debits {@code amount}. Debits aren't gated by balance; only authorizations are. */
    public Entry debit(EventId eventId, Money amount, BusinessDay valueDay, BusinessDay today) {
        requireOpen(today);
        requireNewEvent(eventId);
        requirePositive(amount);
        requireValueDay(valueDay, today);
        Entry entry = new Entry(EntryKind.DEBIT, amount.negate(), valueDay, today, new FromEvent(eventId));
        return append(eventId, List.of(entry)).get(0);
    }

    /**
     * Approves the authorization if available balance stays at or above zero after its hold; otherwise
     * records it as declined, with no hold. A decline is a business outcome, not a rejection.
     */
    public AuthorizationResult authorize(EventId eventId, AuthorizationId authorizationId, Money hold, BusinessDay today) {
        requireOpen(today);
        requireNewEvent(eventId);
        requirePositive(hold);
        if (authorizations.containsKey(authorizationId)) {
            throw new LedgerRejection(ReasonCode.DUPLICATE_AUTHORIZATION_ID, authorizationId + " already exists");
        }
        Money availableAfter = available(today).minus(hold);
        Status status = availableAfter.isNegative() ? Status.DECLINED : Status.ACTIVE;
        Authorization authorization = Authorization.placed(authorizationId, eventId, hold, today, status);
        authorizations.put(authorizationId, authorization);
        handledEvents.add(eventId);
        version++;
        return new AuthorizationResult(authorization, availableAfter);
    }

    /** Settles an active authorization for at most its hold. The unused part of the hold is released. */
    public Entry settle(EventId eventId, AuthorizationId authorizationId, Money amount, BusinessDay valueDay, BusinessDay today) {
        requireOpen(today);
        requireNewEvent(eventId);
        requirePositive(amount);
        requireValueDay(valueDay, today);
        Authorization authorization = requireActive(authorizationId);
        if (valueDay.isBefore(authorization.placedOn())) {
            throw new LedgerRejection(ReasonCode.SETTLEMENT_BEFORE_AUTHORIZATION,
                    valueDay + " is before " + authorizationId + " was placed on " + authorization.placedOn());
        }
        if (amount.compareTo(authorization.hold()) > 0) {
            throw new LedgerRejection(ReasonCode.OVER_SETTLEMENT,
                    amount + " exceeds the " + authorization.hold() + " held for " + authorizationId);
        }
        Entry entry = new Entry(EntryKind.CARD_SETTLEMENT, amount.negate(), valueDay, today, new FromEvent(eventId));
        append(eventId, List.of(entry));
        authorizations.put(authorizationId, authorization.settled(amount, eventId, today));
        return entry;
    }

    /** Cancels an active authorization (e.g. the merchant voids it), releasing its hold. */
    public void voidAuthorization(EventId eventId, AuthorizationId authorizationId, BusinessDay today) {
        requireOpen(today);
        requireNewEvent(eventId);
        Authorization authorization = requireActive(authorizationId);
        authorizations.put(authorizationId, authorization.voided(eventId, today));
        handledEvents.add(eventId);
        version++;
    }

    /**
     * Negates every entry of the target event, on the target's value day. Fees are not touched. Card
     * settlements can't be reversed here: a refund or chargeback is its own event, tied to the authorization.
     */
    public List<Entry> reverse(EventId eventId, EventId targetId, BusinessDay valueDay, BusinessDay today) {
        requireOpen(today);
        requireNewEvent(eventId);
        requireValueDay(valueDay, today);
        List<Entry> target = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.origin() instanceof FromEvent from && from.eventId().equals(targetId)) {
                target.add(entry);
            }
        }
        if (target.isEmpty()) {
            throw new LedgerRejection(ReasonCode.UNKNOWN_REVERSAL_TARGET, targetId + " posted nothing to " + id);
        }
        if (target.get(0).kind() == EntryKind.REVERSAL) {
            throw new LedgerRejection(ReasonCode.CANNOT_REVERSE_A_REVERSAL, targetId + " is itself a reversal");
        }
        if (target.get(0).kind() == EntryKind.CARD_SETTLEMENT) {
            throw new LedgerRejection(ReasonCode.CANNOT_REVERSE_A_SETTLEMENT,
                    targetId + " settled a card authorization; a refund or chargeback is a separate event");
        }
        if (reversedEvents.contains(targetId)) {
            throw new LedgerRejection(ReasonCode.ALREADY_REVERSED, targetId + " was already reversed");
        }
        List<Entry> posted = new ArrayList<>(target.size());
        for (Entry original : target) {
            if (!original.valueDay().equals(valueDay)) {
                throw new LedgerRejection(ReasonCode.REVERSAL_VALUE_DATE_MISMATCH,
                        targetId + " is worth " + original.valueDay() + ", not " + valueDay);
            }
            posted.add(new Entry(EntryKind.REVERSAL, original.amount().negate(), valueDay, today, new FromEvent(eventId)));
        }
        List<Entry> appended = append(eventId, posted);
        reversedEvents.add(targetId);
        return appended;
    }

    // ---------------------------------------------------------------- end of day

    /** Closes {@code day}: {@link #planClose} then {@link #commit}. */
    public DayClose close(BusinessDay day, OverdraftFeePolicy fees, InterestPolicy interest) {
        return commit(planClose(day, fees, interest));
    }

    /**
     * Works out everything closing {@code day} would do, <b>without changing the account</b>:
     *
     * <ol>
     *   <li>Fees: every open value day up to {@code day}, earliest first, judged on its balance as known
     *       now. A fee is dated the overdrawn day and lowers that day and every later one before they are
     *       judged.
     *   <li>Holds active for {@value #AUTHORIZATION_EXPIRY_DAYS} days expire.
     *   <li>Interest: each open day's accrual is recomputed on its balance as known now; any difference from
     *       what was recorded becomes an adjustment record.
     *   <li>Capitalization: on the capitalization day (or the first close after it, if that day's close was
     *       missed), everything accrued so far is credited.
     *   <li>If accruals for already-capitalized days change, in either direction, an alert says by how much.
     * </ol>
     *
     * If anything here throws, the account is exactly as it was.
     *
     * @throws IllegalStateException if a later day has already been closed, or the close would take the
     *     account past its turnover limit (it can use the half reserved for closes)
     */
    public ClosePlan planClose(BusinessDay day, OverdraftFeePolicy fees, InterestPolicy interest) {
        if (lastClosed != null && day.isBefore(lastClosed)) {
            throw new IllegalStateException(id + ": can't close " + day + " after " + lastClosed + " was closed");
        }
        BusinessDay firstOpen = firstOpenValueDay(day);
        List<Entry> toAppend = new ArrayList<>();
        List<Alert> alerts = new ArrayList<>();

        List<BusinessDay> newFeeDays = new ArrayList<>();
        List<BusinessDay> newDaysWithoutSchedule = new ArrayList<>();
        for (BusinessDay d = firstOpen; !d.isAfter(day); d = d.next()) {
            if (feeDays.contains(d) || !fees.isOverdrawn(balance(d, day, toAppend))) {
                continue;
            }
            Optional<Money> fee = fees.feeFor(currency);
            if (fee.isPresent()) {
                toAppend.add(new Entry(EntryKind.OVERDRAFT_FEE, fee.get().negate(), d, day, new OverdraftFee(d)));
                newFeeDays.add(d);
            } else if (!daysWithoutScheduleReported.contains(d)) {
                newDaysWithoutSchedule.add(d);
                alerts.add(new Alert(ReasonCode.FEE_SCHEDULE_MISSING,
                        "overdrawn on " + d + " but no overdraft fee is defined for " + currency));
            }
        }
        List<Entry> feesCharged = List.copyOf(toAppend);

        List<Authorization> expired = new ArrayList<>();
        for (Authorization authorization : authorizations.values()) {
            if (authorization.status() == Status.ACTIVE
                    && authorization.placedOn().daysUntil(day) >= AUTHORIZATION_EXPIRY_DAYS) {
                expired.add(authorization.expired(day));
            }
        }

        List<AccrualRecord> recorded = new ArrayList<>();
        for (BusinessDay d = firstOpen; !d.isAfter(day); d = d.next()) {
            Money target = interest.dailyAccrual(interestBase(d, day, toAppend));
            Money difference = target.minus(accrualFor(d, recorded));
            if (!difference.isZero()) {
                recorded.add(new AccrualRecord(d, difference, day));
            }
        }

        Optional<Entry> capitalization = Optional.empty();
        Money capitalizedAfter = capitalized;
        BusinessDay capitalizedThroughAfter = capitalizedThrough;
        if (capitalizedThrough == null && !day.isBefore(interest.capitalizationDay())) {
            Money due = accruedThrough(day, recorded).minus(capitalized);
            if (due.isPositive()) {
                Entry entry = new Entry(EntryKind.INTEREST, due, day, day, new InterestCapitalization());
                toAppend.add(entry);
                capitalization = Optional.of(entry);
                capitalizedAfter = capitalized.plus(due);
            }
            capitalizedThroughAfter = day;
        }

        // A back-dated entry can restate days that were already capitalized, up or down. Never hide it, and
        // say so when it goes back to zero, so an earlier alert isn't acted on after it stopped being true.
        // The figure is always the full difference from what was capitalized: an adjustment made outside
        // the ledger doesn't change it (AMBIGUITIES 20).
        Money restatementAfter = reportedRestatement;
        if (capitalizedThroughAfter != null) {
            restatementAfter = accruedThrough(capitalizedThroughAfter, recorded).minus(capitalizedAfter);
            if (!restatementAfter.equals(reportedRestatement)) {
                String detail;
                if (restatementAfter.isPositive()) {
                    detail = "restated accruals exceed what was capitalized by " + restatementAfter
                            + ": the customer is owed it; needs a manual adjustment";
                } else if (restatementAfter.isNegative()) {
                    detail = restatementAfter.negate() + " more was capitalized than the restated accruals support;"
                            + " needs a manual adjustment";
                } else {
                    detail = "cleared: accruals for capitalized days match what was capitalized again;"
                            + " the earlier alert of " + reportedRestatement + " no longer applies";
                }
                alerts.add(new Alert(ReasonCode.INTEREST_RESTATED_AFTER_CAPITALIZATION, detail));
            }
        }

        long turnoverAfter;
        try {
            turnoverAfter = turnoverAfter(toAppend, turnoverLimit);
        } catch (ArithmeticException e) {
            throw new IllegalStateException(id + ": closing " + day + " would take the account past its turnover limit", e);
        }

        return new ClosePlan(this, day, version, toAppend, feesCharged, newFeeDays,
                newDaysWithoutSchedule, expired, recorded, capitalization, capitalizedAfter, capitalizedThroughAfter,
                restatementAfter, alerts, turnoverAfter);
    }

    /**
     * Applies a plan from {@link #planClose}. Everything it applies was computed and checked by the plan;
     * it only appends to lists and replaces map values, so on a valid plan it doesn't stop part-way. A JVM
     * error in the middle (such as running out of memory) is outside that guarantee, and nothing is durable.
     * The day is marked closed last.
     *
     * @throws IllegalStateException before changing anything, if the plan is for another account or the
     *     account changed in any way after the plan was made (every change bumps a version number)
     */
    public DayClose commit(ClosePlan plan) {
        if (plan.account != this || plan.versionWhenPlanned != version) {
            throw new IllegalStateException(id + ": stale close plan for " + plan.day);
        }
        entries.addAll(plan.toAppend);
        feeDays.addAll(plan.newFeeDays);
        daysWithoutScheduleReported.addAll(plan.newDaysWithoutSchedule);
        for (Authorization authorization : plan.expired) {
            authorizations.put(authorization.id(), authorization);
        }
        accruals.addAll(plan.accrualsRecorded);
        turnover = plan.turnoverAfter;
        capitalized = plan.capitalizedAfter;
        capitalizedThrough = plan.capitalizedThroughAfter;
        reportedRestatement = plan.restatementAfter;
        lastClosed = plan.day;
        version++;

        Money closing = balance(plan.day, plan.day);
        return new DayClose(plan.day, plan.feesCharged, plan.expired, plan.accrualsRecorded, plan.capitalization,
                plan.alerts, closing, closing.minus(activeHolds()), authorizations());
    }

    // ---------------------------------------------------------------- internals

    private List<Entry> append(EventId eventId, List<Entry> posted) {
        long after;
        try {
            after = turnoverAfter(posted, eventTurnoverLimit());
        } catch (ArithmeticException e) {
            throw new LedgerRejection(ReasonCode.AMOUNT_LIMIT_EXCEEDED, id
                    + " has reached the share of its lifetime turnover limit that events may use");
        }
        entries.addAll(posted);
        turnover = after;
        handledEvents.add(eventId);
        version++;
        return List.copyOf(posted);
    }

    /** Events may use half the turnover limit; the other half is kept for what closes must append. */
    private long eventTurnoverLimit() {
        return turnoverLimit / 2;
    }

    /** Turnover once {@code more} is appended. @throws ArithmeticException if it would pass {@code limit} */
    private long turnoverAfter(List<Entry> more, long limit) {
        long total = turnover;
        for (Entry entry : more) {
            total = Math.addExact(total, Math.abs(entry.amount().minor()));
        }
        if (total > limit) {
            throw new ArithmeticException("past the turnover limit");
        }
        return total;
    }

    /** Once a day is closed, nothing more can be processed on it: its reported figures are final. */
    private void requireOpen(BusinessDay today) {
        if (lastClosed != null && !today.isAfter(lastClosed)) {
            throw new LedgerRejection(ReasonCode.DAY_ALREADY_CLOSED, today + " is already closed on " + id);
        }
    }

    private void requireNewEvent(EventId eventId) {
        if (handledEvents.contains(eventId)) {
            throw new LedgerRejection(ReasonCode.DUPLICATE_EVENT, eventId + " was already applied to " + id);
        }
    }

    private void requirePositive(Money amount) {
        if (amount.currency() != currency) {
            throw new LedgerRejection(ReasonCode.CURRENCY_MISMATCH, amount + " on a " + currency + " account");
        }
        if (!amount.isPositive()) {
            throw new LedgerRejection(ReasonCode.NON_POSITIVE_AMOUNT, "amount must be positive, was " + amount);
        }
        if (amount.minor() > eventTurnoverLimit()) {
            throw new LedgerRejection(ReasonCode.AMOUNT_LIMIT_EXCEEDED, amount + " exceeds the amount limit");
        }
    }

    private void requireValueDay(BusinessDay valueDay, BusinessDay today) {
        if (valueDay.isAfter(today)) {
            throw new LedgerRejection(ReasonCode.FORWARD_VALUE_DATE, valueDay + " is after " + today);
        }
        if (valueDay.isBefore(openedOn)) {
            throw new LedgerRejection(ReasonCode.VALUE_DATE_BEFORE_ACCOUNT_OPENED, id + " opened on " + openedOn);
        }
        if (valueDay.daysUntil(today) > MAX_BACK_VALUE_DAYS) {
            throw new LedgerRejection(ReasonCode.BACK_VALUE_REQUIRES_APPROVAL,
                    valueDay + " is more than " + MAX_BACK_VALUE_DAYS + " days before " + today);
        }
    }

    private Authorization requireActive(AuthorizationId authorizationId) {
        Authorization authorization = authorizations.get(authorizationId);
        if (authorization == null) {
            throw new LedgerRejection(ReasonCode.UNKNOWN_AUTHORIZATION, "no authorization " + authorizationId + " on " + id);
        }
        ReasonCode refusal = switch (authorization.status()) {
            case ACTIVE -> null;
            case DECLINED -> ReasonCode.AUTHORIZATION_DECLINED;
            case SETTLED -> ReasonCode.AUTHORIZATION_ALREADY_SETTLED;
            case EXPIRED -> ReasonCode.AUTHORIZATION_EXPIRED;
            case VOIDED -> ReasonCode.AUTHORIZATION_VOIDED;
        };
        if (refusal != null) {
            throw new LedgerRejection(refusal, authorizationId + " is " + authorization.status());
        }
        return authorization;
    }

    /** Fees and interest are only re-evaluated as far back as a value date may reach. */
    private BusinessDay firstOpenValueDay(BusinessDay day) {
        return BusinessDay.of(Math.max(openedOn.number(), day.number() - MAX_BACK_VALUE_DAYS));
    }

    /** {@link #balance(BusinessDay, BusinessDay)} including entries a close is about to append. */
    private Money balance(BusinessDay valueDay, BusinessDay knownAsOf, List<Entry> pending) {
        Money total = Money.zero(currency);
        for (Entry entry : entries) {
            if (entry.countsFor(valueDay, knownAsOf)) {
                total = total.plus(entry.amount());
            }
        }
        for (Entry entry : pending) {
            if (entry.countsFor(valueDay, knownAsOf)) {
                total = total.plus(entry.amount());
            }
        }
        return total;
    }

    /** The day's balance without interest capitalized on that same day: it's credited after the accrual. */
    private Money interestBase(BusinessDay valueDay, BusinessDay knownAsOf, List<Entry> pending) {
        Money base = balance(valueDay, knownAsOf, pending);
        for (Entry entry : entries) {
            if (entry.kind() == EntryKind.INTEREST && entry.valueDay().equals(valueDay)
                    && entry.countsFor(valueDay, knownAsOf)) {
                base = base.minus(entry.amount());
            }
        }
        return base;
    }

    private Money accruedThrough(BusinessDay lastValueDay, List<AccrualRecord> pending) {
        Money total = Money.zero(currency);
        for (AccrualRecord accrual : accruals) {
            if (!accrual.valueDay().isAfter(lastValueDay)) {
                total = total.plus(accrual.amount());
            }
        }
        for (AccrualRecord accrual : pending) {
            if (!accrual.valueDay().isAfter(lastValueDay)) {
                total = total.plus(accrual.amount());
            }
        }
        return total;
    }

    private Money accrualFor(BusinessDay valueDay, List<AccrualRecord> pending) {
        Money total = Money.zero(currency);
        for (AccrualRecord accrual : accruals) {
            if (accrual.valueDay().equals(valueDay)) {
                total = total.plus(accrual.amount());
            }
        }
        for (AccrualRecord accrual : pending) {
            if (accrual.valueDay().equals(valueDay)) {
                total = total.plus(accrual.amount());
            }
        }
        return total;
    }
}
