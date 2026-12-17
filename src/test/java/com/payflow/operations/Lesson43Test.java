package com.payflow.operations;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson43Test {
    @Test void 구버전_쓰기와_신버전_쓰기를_함께_허용한다() throws Exception {
        var db = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        var old = new ReleaseCatalog(db);
        old.oldWrite("A", 100_000);
        var next = new ReleaseCatalog(db);
        next.expand();
        assertEquals("LEGACY", next.policy("A"));
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var b = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                old.oldWrite("B", 200_000);
                return true;
            });
            var c = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                next.newWrite("C", 300_000, "RESERVE");
                return true;
            });
            assertTrue(b.get(10, TimeUnit.SECONDS) && c.get(10, TimeUnit.SECONDS));
        }
        next.backfill();
        next.backfill();
        assertEquals("LEGACY", next.policy("B"));
        assertEquals("RESERVE", next.policy("C"));
        assertEquals(600_000, old.total());
    }
}
