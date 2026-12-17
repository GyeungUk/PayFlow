package com.payflow.gateway;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.*;

import static com.payflow.gateway.BankReply.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson29Test {
    @Test
    void 느린_기관의_지연과_다른_기관의_대기를_분리한다() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var budget = Duration.ofSeconds(5);
        try (var lanes = new BankLanes(Set.of("A", "B"), 1);
             var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            var slow = tasks.submit(() -> lanes.call("A", budget, () -> {
                entered.countDown();
                release.await();
                return PAID;
            }));
            try {
                assertTrue(entered.await(3, TimeUnit.SECONDS));
                assertThrows(RejectedExecutionException.class,
                        () -> lanes.call("A", budget, () -> PAID));
                long start = System.nanoTime();
                assertEquals(PAID, lanes.call("B", budget, () -> PAID));
                long elapsed = System.nanoTime() - start;
                assertTrue(elapsed < budget.toNanos());
                assertFalse(slow.isDone());
                System.out.println("B 기관 지연 측정(ns) " + elapsed);
            } finally {
                release.countDown();
            }
            assertEquals(PAID, slow.get(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void 대기_한도를_넘으면_송금_결과를_단정하지_않는다() throws Exception {
        try (var lanes = new BankLanes(Set.of("A"), 1)) {
            assertEquals(UNKNOWN, lanes.call("A", Duration.ofMillis(100), () -> {
                new CountDownLatch(1).await();
                return PAID;
            }));
        }
    }
}
