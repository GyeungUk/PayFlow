package com.payflow.closing;

import com.payflow.bank.Payment;
import com.payflow.recovery.BatchReport;
import com.payflow.recovery.BatchReport.Item;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import java.util.stream.IntStream;
import static com.payflow.closing.PendingMonitor.Change.*;
import static com.payflow.recovery.BatchReport.State.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson39Test {
    private final Instant now = Instant.parse("2026-12-16T00:00:00Z");
    private final PendingMonitor monitor = new PendingMonitor(5, 500_000, Duration.ofHours(1));
    private final BatchReport batch = new BatchReport("B", IntStream.rangeClosed(1, 1_000)
            .mapToObj(i -> new Item(new Payment("P" + i, "S", "A" + i, 100_000),
                    i == 500 ? CHECKING : PAID)).toList());

    @Test
    void 하루가_지난_한_건을_찾고_해소하면_경보를_내린다() {
        var times = Map.of("P500", now.minus(Duration.ofDays(1)));
        var first = monitor.inspect(batch, times, now, false);
        assertEquals(999, batch.paid());
        assertEquals(OPEN, first.change());
        assertEquals(Duration.ofHours(24), first.oldest());
        assertEquals(100_000, first.won());
        assertEquals(UNCHANGED, monitor.inspect(batch, times, now, first.firing()).change());
        var done = batch.items().stream().map(i -> new Item(i.payment(), PAID)).toList();
        var clear = monitor.inspect(new BatchReport("B", done), times, now, true);
        assertEquals(CLEAR, clear.change());
        assertEquals(0, clear.count());
    }

    @Test
    void 건수나_금액도_독립적으로_경보를_발생시킨다() {
        var times = Map.of("P500", now);
        var count = new PendingMonitor(1, 500_000, Duration.ofHours(1));
        var won = new PendingMonitor(5, 100_000, Duration.ofHours(1));
        assertTrue(count.inspect(batch, times, now, false).firing());
        assertTrue(won.inspect(batch, times, now, false).firing());
        assertFalse(monitor.inspect(batch, times, now, false).firing());
        assertThrows(IllegalArgumentException.class, () -> monitor.inspect(batch, Map.of(), now, false));
    }
}
