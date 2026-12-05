package com.m13.finderskeepers.theme;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScheduleTest {

    private static final ZoneId EDMONTON = ZoneId.of("America/Edmonton");

    private static ZonedDateTime at(int y, int m, int d, int h) {
        return ZonedDateTime.of(y, m, d, h, 0, 0, 0, EDMONTON);
    }

    @Test
    void easterSundayKnownDates() {
        assertEquals(LocalDate.of(2024, 3, 31), Schedule.easterSunday(2024));
        assertEquals(LocalDate.of(2025, 4, 20), Schedule.easterSunday(2025));
        assertEquals(LocalDate.of(2026, 4, 5), Schedule.easterSunday(2026));
        assertEquals(LocalDate.of(2027, 3, 28), Schedule.easterSunday(2027));
        assertEquals(LocalDate.of(2028, 4, 16), Schedule.easterSunday(2028));
    }

    @Test
    void christmasWrapsIntoJanuary() {
        Schedule s = new Schedule(true, "12-01", "01-06", List.of());
        assertTrue(s.current(at(2026, 12, 1, 0)).isPresent());
        assertTrue(s.current(at(2026, 12, 25, 12)).isPresent());
        var jan = s.current(at(2027, 1, 6, 23));
        assertTrue(jan.isPresent());
        assertEquals(2026, jan.get().year(), "January belongs to the season that started in December");
        assertTrue(s.current(at(2027, 1, 7, 0)).isEmpty(), "end day is inclusive, the next day is not");
        assertTrue(s.current(at(2026, 11, 30, 23)).isEmpty());
        assertEquals(LocalDate.of(2027, 12, 1), s.next(at(2027, 1, 7, 0)).orElseThrow().start().toLocalDate());
    }

    @Test
    void easterWindowAroundEasterSunday() {
        Schedule s = new Schedule(true, "easter-7", "easter+7", List.of());
        // 2027: Easter Mar 28 -> Mar 21 .. Apr 4
        assertTrue(s.current(at(2027, 3, 20, 23)).isEmpty());
        assertTrue(s.current(at(2027, 3, 21, 0)).isPresent());
        assertTrue(s.current(at(2027, 4, 4, 23)).isPresent());
        assertTrue(s.current(at(2027, 4, 5, 0)).isEmpty());
    }

    @Test
    void oneOffWindows() {
        Schedule s = new Schedule(true, null, null, List.of("2027-02-06/2027-02-20"));
        assertTrue(s.enabled());
        assertTrue(s.current(at(2027, 2, 6, 0)).isPresent());
        assertTrue(s.current(at(2027, 2, 21, 0)).isEmpty());
        assertEquals(2027, s.next(at(2026, 12, 5, 0)).orElseThrow().year());
    }

    @Test
    void disabledHasNoWindows() {
        Schedule s = new Schedule(false, "10-15", "11-01", List.of());
        assertFalse(s.enabled());
        assertTrue(s.current(at(2026, 10, 20, 0)).isEmpty());
        assertTrue(s.next(at(2026, 1, 1, 0)).isEmpty());
    }

    @Test
    void badSpecsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Schedule(true, "december", "01-06", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Schedule(true, "12-01", null, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Schedule(true, null, null, List.of("2027-02-06")));
    }
}
