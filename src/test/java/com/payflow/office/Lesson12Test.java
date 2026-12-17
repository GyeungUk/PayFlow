package com.payflow.office;

import com.payflow.bank.JdbcBank;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.*;
import static com.payflow.office.ApprovalDesk.Role.*;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson12Test {
    @Test
    void 인계와_취소_중_하나만_성공한다() throws Exception {
        String database = url();
        var desk = new ApprovalDesk(database);
        var runner = new ApprovalDesk(database);
        var bank = new JdbcBank(url());
        bank.open("SCHOOL", 100_000);
        bank.open("student", 0);
        desk.grant("A", "S", "SCHOOL", AUTHOR);
        desk.grant("B", "S", "SCHOOL", APPROVER);
        int v = desk.submit("A", "S", "batch", List.of(pay("P", "student")));
        var due = Instant.parse("2026-12-16T00:00:00Z");
        desk.approve("B", "batch", v, due);
        assertTrue(runner.claim("batch", v, due.minusMillis(1)).isEmpty());

        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var cancel = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return desk.cancel("B", "batch", v);
            });
            var run = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                var rows = runner.claim("batch", v, due);
                rows.forEach(bank::send);
                return rows.size();
            });
            boolean cancelled = cancel.get(10, TimeUnit.SECONDS);
            int sent = run.get(10, TimeUnit.SECONDS);
            assertEquals(cancelled ? 0 : 1, sent);
            assertEquals(sent, bank.entries("P"));
            assertEquals(sent * 100_000L, bank.balance("student"));
            assertTrue(runner.claim("batch", v, due).isEmpty());
            assertFalse(desk.cancel("B", "batch", v));
        }
    }
}
