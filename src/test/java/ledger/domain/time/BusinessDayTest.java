package ledger.domain.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BusinessDayTest {

    @Test
    void daysAreNumberedFromOne() {
        assertThrows(IllegalArgumentException.class, () -> BusinessDay.of(0));
        assertEquals("Day 2", BusinessDay.of(2).toString());
    }

    @Test
    void ordersAndSteps() {
        BusinessDay day2 = BusinessDay.of(2);
        assertEquals(BusinessDay.of(3), day2.next());
        assertTrue(day2.isBefore(BusinessDay.of(5)));
        assertTrue(BusinessDay.of(5).isAfter(day2));
        assertEquals(3, day2.daysUntil(BusinessDay.of(5)));
    }
}
