package com.payflow.office;

import java.time.LocalDate;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson17Test {
    @Test
    void 같은_영업일의_두_명단이_한도를_동시에_예약한다() throws Exception {
        var database = url();
        var first = new DayLimit(database);
        var other = new DayLimit(database);
        var day = LocalDate.of(2026, 12, 16);
        first.set("S", day, 100_000);
        first.set("S", day.plusDays(1), 100_000);
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return first.reserve("A", "S", day, 80_000);
            });
            var b = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return other.reserve("B", "S", day, 80_000);
            });
            boolean won = a.get(10, TimeUnit.SECONDS);
            assertNotEquals(won, b.get(10, TimeUnit.SECONDS));
            assertEquals(20_000, first.remaining("S", day));
            String winner = won ? "A" : "B";
            assertTrue(first.finish(winner, false));
            assertFalse(other.finish(winner, false));
            assertEquals(100_000, first.remaining("S", day));
            assertTrue(first.reserve("C", "S", day, 100_000));
            assertTrue(first.finish("C", true));
            assertFalse(other.finish("C", false));
            assertEquals(0, first.remaining("S", day));
            assertEquals(100_000, first.remaining("S", day.plusDays(1)));
        }
    }

    @Test
    void 같은_명단_번호가_이미_있으면_한도_변경도_취소한다() {
        var limits = new DayLimit(url());
        var day = LocalDate.of(2026, 12, 16);
        limits.set("S", day, 100_000);
        assertTrue(limits.reserve("A", "S", day, 40_000));
        assertThrows(IllegalArgumentException.class, () -> limits.reserve("A", "S", day, 40_000));
        assertEquals(60_000, limits.remaining("S", day));
    }
}
