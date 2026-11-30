package ledger.adapter.out.memory;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import ledger.application.port.out.AccountRepository;
import ledger.domain.account.AccountId;
import ledger.domain.account.AccountLedger;

/**
 * Keeps aggregates in a map and hands out the live objects. Thread-safe for adding and finding; using
 * an aggregate safely is the caller's job (hold the account's lock).
 */
public final class InMemoryAccountRepository implements AccountRepository {

    private final ConcurrentHashMap<AccountId, AccountLedger> accounts = new ConcurrentHashMap<>();

    @Override
    public void add(AccountLedger account) {
        if (accounts.putIfAbsent(account.id(), account) != null) {
            throw new IllegalArgumentException("account " + account.id() + " already exists");
        }
    }

    @Override
    public Optional<AccountLedger> find(AccountId account) {
        return Optional.ofNullable(accounts.get(account));
    }

    @Override
    public List<AccountLedger> all() {
        return accounts.values().stream().sorted(Comparator.comparing(AccountLedger::id)).toList();
    }
}
