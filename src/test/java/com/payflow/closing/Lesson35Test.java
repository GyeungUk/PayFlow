package com.payflow.closing;

import com.payflow.closing.NetSettlement.Transfer;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static com.payflow.closing.NetSettlement.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson35Test {
    private final Transfer a = new Transfer("P1", "A", "B", 100_000);
    private final Transfer b = new Transfer("P2", "B", "A", 30_000);

    @Test
    void 순액_계산과_결제_확인을_나눈다() {
        var rows = List.of(a, b);
        var totals = calculate(rows);
        assertEquals(-70_000, totals.get("A").net());
        assertEquals(70_000, totals.get("B").net());

        assertEquals(Set.of("A", "B"), differences(rows, Map.of()));
        assertEquals(Set.of("B"), differences(rows, Map.of("A", -70_000L, "B", 60_000L)));
        assertTrue(differences(rows, Map.of("A", -70_000L, "B", 70_000L)).isEmpty());
    }

    @Test
    void 중복_입금과_범위_초과를_거절한다() {
        assertThrows(IllegalArgumentException.class, () -> calculate(List.of(a, a)));
        var large = new Transfer("P3", "A", "B", Long.MAX_VALUE);
        assertThrows(ArithmeticException.class, () -> calculate(List.of(a, large)));
    }
}
