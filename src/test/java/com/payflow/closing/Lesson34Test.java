package com.payflow.closing;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class Lesson34Test {
    private final LocalDate friday = LocalDate.of(2026, 12, 18);
    private final BusinessDay calendar = new BusinessDay(Set.of(friday.plusDays(3)));
    private final Instant midnight = Instant.parse("2026-12-18T15:00:00Z");

    @Test
    void 월요일을_쉬고_화요일에_금요일_마감을_재실행한다() {
        var ledger = List.of(
                new BusinessDay.Entry(midnight.minusSeconds(1), 100),
                new BusinessDay.Entry(midnight, 200));
        var first = calendar.close(friday, ledger, Clock.fixed(midnight, ZoneOffset.UTC));
        var nextDay = calendar.next(friday);
        assertEquals(DayOfWeek.TUESDAY, nextDay.getDayOfWeek());

        var later = Clock.fixed(nextDay.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC);
        var replay = calendar.close(friday, ledger, later);
        assertNotEquals(first.executedAt(), replay.executedAt());
        assertEquals(new BusinessDay.Totals(friday, 1, 100), replay.totals());
        assertEquals(first.totals(), replay.totals());
    }

    @Test
    void 휴무일이나_진행_중인_업무일은_마감하지_않는다() {
        var early = Clock.fixed(midnight.minusSeconds(1), ZoneOffset.UTC);
        assertThrows(IllegalStateException.class, () -> calendar.close(friday, List.of(), early));
        assertThrows(IllegalArgumentException.class,
                () -> calendar.close(friday.plusDays(3), List.of(), early));
    }
}
