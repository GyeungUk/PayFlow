package com.payflow.office;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import static com.payflow.office.ApprovalDesk.Role.*;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson10Test {
    @Test
    void 결재자_역할이_있어도_내가_올린_건은_결재할_수_없다() {
        var desk = new ApprovalDesk(url());
        desk.grant("writer", "S", "SCHOOL", AUTHOR);
        desk.grant("writer", "S", "SCHOOL", APPROVER);
        var rows = List.of(pay("P1", "001234"));
        int v = desk.submit("writer", "S", "B", rows);
        assertThrows(SecurityException.class, () -> desk.approve("writer", "B", v, Instant.EPOCH));

        desk.grant("reviewer", "OTHER", "SCHOOL", APPROVER);
        desk.grant("reviewer", "S", "OTHER", APPROVER);
        assertThrows(SecurityException.class, () -> desk.approve("reviewer", "B", v, Instant.EPOCH));
        assertTrue(desk.claim("B", v, Instant.EPOCH).isEmpty());

        desk.grant("reviewer", "S", "SCHOOL", APPROVER);
        desk.approve("reviewer", "B", v, Instant.EPOCH);
        assertEquals(rows, desk.claim("B", v, Instant.EPOCH));
    }
}
