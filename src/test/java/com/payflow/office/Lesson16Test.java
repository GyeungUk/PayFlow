package com.payflow.office;

import com.payflow.bank.Result;
import org.junit.jupiter.api.Test;
import java.util.stream.IntStream;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson16Test {
    @Test
    void 같은_잔액으로_두_지급_정책을_비교한다() {
        var partial = new JournalBank(url());
        var full = new JournalBank(url());
        var rows = IntStream.rangeClosed(1, 64)
                .mapToObj(i -> pay("P" + i, "S" + i)).toList();
        for (var bank : new JournalBank[]{partial, full}) {
            bank.open("SCHOOL", 6_000_000);
            rows.forEach(p -> bank.open(p.to(), 20_000));
        }

        assertEquals(60, rows.stream().map(partial::send).filter(r -> r == Result.PAID).count());
        assertEquals(0, partial.balance("SCHOOL"));
        assertThrows(IllegalStateException.class, () -> full.holdAll(rows));
        assertEquals(6_000_000, full.available("SCHOOL"));
        for (var p : rows) {
            assertTrue(full.lookup(p).isEmpty());
            assertEquals(20_000, full.balance(p.to()));
        }

        var smaller = rows.subList(0, 60);
        full.holdAll(smaller);
        assertEquals(0, full.available("SCHOOL"));
        assertEquals(6_000_000, full.balance("SCHOOL"));
        smaller.forEach(p -> assertTrue(full.capture(p.id())));
        assertEquals(0, full.balance("SCHOOL"));
    }
}
