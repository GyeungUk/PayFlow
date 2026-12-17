package com.payflow.operations;

import org.junit.jupiter.api.Test;
import com.payflow.closing.Reconciliation;
import com.payflow.office.ApprovalDesk;
import java.util.List;
import static com.payflow.recovery.BatchReport.State.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson48Test {
    @Test void 두_은행의_입금과_남은_금액으로_승인액을_설명한다() {
        var report = ScholarshipClose.run();
        assertEquals(List.of("SUBMIT", "APPROVE", "CLAIM"),
                report.history().stream().map(ApprovalDesk.Decision::action).toList());
        assertEquals(997, report.first().paid());
        assertEquals(2, report.first().checking());
        assertEquals(998, report.last().paid());
        assertEquals(1_000, report.sends());
        assertEquals(2, report.lookups());
        assertEquals(1, report.differences().size());
        var issue = report.differences().getFirst();
        assertEquals("P1000", issue.paymentId());
        assertEquals(Reconciliation.Kind.LOCAL_ONLY, issue.kind());
        var summary = report.summary();
        assertEquals(100_000_000, summary.approvedWon());
        assertEquals(99_800_000, summary.amount(PAID));
        assertEquals(100_000, summary.amount(REJECTED));
        assertEquals(100_000, summary.amount(CHECKING));
        assertEquals(issue.paymentId(), summary.carry().getFirst().paymentId());
        assertEquals(49_900_000, report.paidByBank().get("A"));
        assertEquals(49_900_000, report.paidByBank().get("B"));
        System.out.printf("approved=%d paid=%d rejected=%d checking=%d carry=%s%n",
                summary.approvedWon(), summary.amount(PAID), summary.amount(REJECTED),
                summary.amount(CHECKING), issue.paymentId());
    }
}
