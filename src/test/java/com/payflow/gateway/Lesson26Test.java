package com.payflow.gateway;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class Lesson26Test {
    @Test
    void 임대가_끝나면_옛_작업자는_완료할_수_없다() {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        var first = new DispatchQueue(url);
        var other = new DispatchQueue(url);
        first.enqueue(List.of("P7"));
        var initial = first.claim("P7", 0, 500).orElseThrow();
        assertTrue(other.claim("P7", 499, 500).isEmpty());
        var takeover = other.claim("P7", 500, 500).orElseThrow();
        assertEquals(initial.generation() + 1, takeover.generation());
        assertFalse(first.finish(initial, 501));
        assertTrue(other.finish(takeover, 502));
        assertFalse(other.finish(takeover, 503));
        assertTrue(first.claim("P7", 1000, 500).isEmpty());
    }

    @Test
    void 동시에_두_작업자가_선점해도_하나만_성공한다() throws Exception {
        var queue = new DispatchQueue("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        queue.enqueue(List.of("P8"));
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var jobs = List.of(1, 2).stream().map(worker -> pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return queue.claim("P8", 100, 500).isPresent();
            })).toList();
            assertNotEquals(jobs.get(0).get(5, TimeUnit.SECONDS),
                    jobs.get(1).get(5, TimeUnit.SECONDS));
        }
    }
}
