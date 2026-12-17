package com.payflow.operations;

import com.payflow.bank.*;
import com.payflow.recovery.DurableBatch;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson47Test {
    @Test void 응답_대기중인_작업자를_종료하고_신규_접수를_통제한다() throws Exception {
        String db = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        var bank = new JdbcBank("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        bank.open("school", 200_000);
        bank.open("Kim", 20_000);
        bank.open("Lee", 20_000);
        var committed = new CountDownLatch(1);
        Bank slow = new Bank() {
            public Result send(Payment p) {
                bank.send(p);
                committed.countDown();
                try {
                    new CountDownLatch(1).await(10, TimeUnit.SECONDS);
                    throw new AssertionError("중단 신호 누락");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new CancellationException();
                }
            }
            public Optional<Result> lookup(Payment p) { return bank.lookup(p); }
        };
        var old = new DurableBatch(db, slow);
        var control = new IncidentStop(Clock.systemUTC());
        var rows = List.of(new Payment("A", "school", "Kim", 100_000),
                new Payment("B", "school", "Lee", 100_000));
        old.register("run", rows);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var job = executor.submit(() -> old.resume("run"));
            assertTrue(committed.await(5, TimeUnit.SECONDS));
            control.stop(old.inspect("run"));
            assertTrue(job.cancel(true));
        }
        var next = new DurableBatch(db, bank);
        control.inspect(next.inspect("run"));
        assertThrows(IllegalStateException.class, () -> control.accept(() -> fail("접수됨")));
        assertThrows(IllegalStateException.class, () -> control.reopen(next));
        assertEquals(2, next.resume("run").paid());
        control.reopen(next);
        assertEquals(List.of(2, 2, 0), control.history().stream().map(IncidentStop.Step::unresolved).toList());
        assertEquals(0, bank.balance("school"));
        for (var row : rows) {
            assertEquals(1, bank.entries(row.id()));
            assertEquals(120_000, bank.balance(row.to()));
        }
        control.history().forEach(System.out::println);
    }
}
