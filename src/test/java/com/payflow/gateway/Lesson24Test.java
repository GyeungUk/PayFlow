package com.payflow.gateway;

import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class Lesson24Test {
    @Test
    void 조회_실패와_늦은_확정_응답의_순서가_바뀌어도_지급을_유지한다() throws Exception {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        var send = new BankTrace(url);
        var poll = new BankTrace(url);
        var p = new Payment("P5", "school", "lee", 100_000);
        send.begin(p, "send", "B5");
        poll.begin(p, "poll", "B5");
        var release = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var late = pool.submit(() -> {
                assertTrue(release.await(5, TimeUnit.SECONDS));
                send.complete("send", "B5", Result.PAID);
                return send.outcome("P5");
            });
            var before = poll.outcome("P5");
            assertTrue(before.isEmpty());
            poll.complete("poll", "B5", Result.PAID);
            release.countDown();
            assertEquals(Result.PAID, late.get(10, TimeUnit.SECONDS).orElseThrow());
            assertThrows(IllegalStateException.class,
                    () -> poll.complete("poll", "B5", Result.REJECTED));
            assertEquals(Result.PAID, send.outcome("P5").orElseThrow());
        }
    }

    @Test
    void 송금_응답이_먼저면_뒤늦은_조회도_완료로_읽는다() {
        var trace = new BankTrace("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        trace.begin(new Payment("P6", "school", "lee", 10), "request", "B6");
        trace.complete("request", "B6", Result.PAID);
        assertEquals(Result.PAID, trace.outcome("P6").orElseThrow());
    }
}
