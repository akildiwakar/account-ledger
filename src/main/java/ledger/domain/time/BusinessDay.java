package ledger.domain.time;

/** A business day in the ledger's window, numbered from 1. No calendar: Day 2 is simply the day after Day 1. */
public record BusinessDay(int number) implements Comparable<BusinessDay> {

    public BusinessDay {
        if (number < 1) {
            throw new IllegalArgumentException("business days start at 1, was " + number);
        }
    }

    public static BusinessDay of(int number) {
        return new BusinessDay(number);
    }

    public BusinessDay next() {
        return new BusinessDay(Math.addExact(number, 1));
    }

    /** Whole days from this day to {@code later}; negative if {@code later} is earlier. */
    public int daysUntil(BusinessDay later) {
        return later.number - number;
    }

    public boolean isBefore(BusinessDay other) {
        return number < other.number;
    }

    public boolean isAfter(BusinessDay other) {
        return number > other.number;
    }

    @Override
    public int compareTo(BusinessDay other) {
        return Integer.compare(number, other.number);
    }

    @Override
    public String toString() {
        return "Day " + number;
    }
}
