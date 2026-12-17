package com.payflow.gateway;

import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.recovery.DurableBatch;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class Lesson28Test {
    @Test
    void 승인과_전달을_분리하고_중복_전달을_흡수한다() {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        var bank = new JdbcBank(url);
        bank.open("school", 200_000);
        bank.open("kim", 0);
        var p = new Payment("P10", "school", "kim", 100_000);
        var outbox = new ApprovalOutbox(url);
        assertThrows(IllegalStateException.class,
                () -> outbox.approve("B", "reviewer", List.of(p, p)));
        assertTrue(outbox.pending().isEmpty());
        outbox.approve("B", "reviewer", List.of(p));

        var restart = new ApprovalOutbox(url);
        assertEquals(List.of("B"), restart.pending());
        var batch = new DurableBatch(url, bank);
        batch.register("B", List.of(p));
        restart.deliver("B", batch);
        assertTrue(restart.pending().isEmpty());
        assertEquals(1, batch.resume("B").paid());
        restart.deliver("B", batch);
        assertEquals(1, batch.resume("B").paid());
        assertEquals(1, bank.entries("P10"));
        assertEquals(100_000, bank.balance("kim"));
    }
}
