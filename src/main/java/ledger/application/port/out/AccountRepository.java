package ledger.application.port.out;

import java.util.List;
import java.util.Optional;
import ledger.domain.account.AccountId;
import ledger.domain.account.AccountLedger;

/**
 * Where account aggregates live. The in-memory adapter hands out the live aggregate, so callers must
 * hold that account's lock while using it (docs/adr/0005).
 */
public interface AccountRepository {

    /** @throws IllegalArgumentException if an account with the same id already exists */
    void add(AccountLedger account);

    Optional<AccountLedger> find(AccountId account);

    /** Every account, ordered by id so that anything built from this list is deterministic. */
    List<AccountLedger> all();
}
