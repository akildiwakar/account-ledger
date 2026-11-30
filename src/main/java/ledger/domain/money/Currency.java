package ledger.domain.money;

/** The currencies this ledger holds, each with the number of decimal places it is stored and rounded at. */
public enum Currency {
    AED(2),
    BHD(3);

    private final int scale;

    Currency(int scale) {
        this.scale = scale;
    }

    /** Decimal places: 2 for AED (fils), 3 for BHD (fils). */
    public int scale() {
        return scale;
    }
}
