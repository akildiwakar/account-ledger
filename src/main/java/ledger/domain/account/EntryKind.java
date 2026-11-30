package ledger.domain.account;

import ledger.domain.money.Money;

/** What an entry represents, and the sign its amount must have. */
public enum EntryKind {
    CREDIT,
    DEBIT,
    CARD_SETTLEMENT,
    REVERSAL,
    OVERDRAFT_FEE,
    INTEREST;

    boolean permits(Money amount) {
        return switch (this) {
            case CREDIT, INTEREST -> amount.isPositive();
            case DEBIT, CARD_SETTLEMENT, OVERDRAFT_FEE -> amount.isNegative();
            case REVERSAL -> !amount.isZero();
        };
    }
}
