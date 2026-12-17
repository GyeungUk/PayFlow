package com.payflow.gateway;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static com.payflow.gateway.ReviewSchedule.Decision.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson27Test {
    @Test
    void 네_작업자가_경합해도_한_번만_조회하고_일정을_보존한다() throws Exception {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        var schedule = new ReviewSchedule(url, () -> 17);
        schedule.add("P9");
        var gate = new CyclicBarrier(4);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var jobs = IntStream.range(0, 4).mapToObj(i -> pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return schedule.reserve("P9", 0);
            })).toList();
            int slots = 0;
            for (var job : jobs) if (job.get(5, TimeUnit.SECONDS) == LOOKUP) slots++;
            assertEquals(1, slots);
        }
        var restart = new ReviewSchedule(url, () -> 17);
        assertEquals(WAIT, restart.reserve("P9", 1016));
        assertEquals(LOOKUP, restart.reserve("P9", 1017));
        assertEquals(WAIT, restart.reserve("P9", 3033));
        assertEquals(LOOKUP, restart.reserve("P9", 3034));
        assertEquals(MANUAL, restart.reserve("P9", 7051));
    }
}
