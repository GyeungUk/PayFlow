package com.payflow.office;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import static com.payflow.office.ApprovalDesk.Role.*;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson11Test {
    @Test
    void 계좌_한_자리만_바뀌어도_다시_승인한다() {
        var desk = new ApprovalDesk(url());
        desk.grant("A", "S", "SCHOOL", AUTHOR);
        desk.grant("B", "S", "SCHOOL", APPROVER);
        var now = Instant.EPOCH;
        int first = desk.submit("A", "S", "batch", List.of(pay("P", "001234")));
        desk.approve("B", "batch", first, now);
        var corrected = List.of(pay("P", "001235"));
        int second = desk.submit("A", "S", "batch", corrected);

        assertEquals(2, second);
        assertTrue(desk.claim("batch", first, now).isEmpty());
        assertTrue(desk.claim("batch", second, now).isEmpty());
        assertThrows(IllegalStateException.class, () -> desk.approve("B", "batch", first, now));
        desk.approve("B", "batch", second, now);
        assertEquals(corrected, desk.claim("batch", second, now));
        var history = desk.history("B", "batch");
        assertEquals(List.of(1, 1, 2, 2, 2), history.stream().map(ApprovalDesk.Decision::version).toList());
        assertEquals("APPROVE", history.get(3).action());
        assertThrows(IllegalStateException.class, () -> desk.submit("A", "S", "batch", corrected));
    }
}
