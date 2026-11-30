package ledger.domain.account;

import ledger.domain.money.Money;

/** The authorization as decided, and the available balance it was decided on (after the hold). */
public record AuthorizationResult(Authorization authorization, Money availableAfter) {}
