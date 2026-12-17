package com.payflow.office;

import com.payflow.office.AwardRegistry.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson07Test {
    @Test
    void 같은_지급_근거는_한번만_허용한다() {
        var database = url();
        var registry = new AwardRegistry(database);
        var merit = new Cycle("S", "2026-2", "성적", 1);
        var work = new Cycle("S", "2026-2", "근로", 1);
        var first = new Award("A", pay("P1", "001234"));
        registry.register(merit, List.of(first));

        var reopened = new AwardRegistry(database);
        var again = new Award("A", pay("P2", "001234"));
        assertThrows(IllegalArgumentException.class,
                () -> reopened.register(merit, List.of(again)));
        assertEquals(List.of(again.payment()), reopened.register(work, List.of(again)));
    }

    @Test
    void 중간에_한_명이_겹치면_앞선_행도_롤백한다() {
        var registry = new AwardRegistry(url());
        var cycle = new Cycle("S", "2026-2", "성적", 1);
        registry.register(cycle, List.of(new Award("A", pay("P1", "a"))));
        var b = new Award("B", pay("P2", "b"));
        var a = new Award("A", pay("P3", "changed"));
        assertThrows(IllegalArgumentException.class, () -> registry.register(cycle, List.of(b, a)));
        assertEquals(1, registry.register(cycle, List.of(b)).size());
    }
}
