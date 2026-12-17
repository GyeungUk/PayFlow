package com.payflow.closing;

import com.payflow.bank.Payment;
import com.payflow.closing.ClosingSummary.Carry;
import com.payflow.recovery.BatchReport;
import com.payflow.recovery.BatchReport.Item;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.stream.IntStream;
import static com.payflow.recovery.BatchReport.State.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson36Test {
    @Test
    void 일억_원의_행방을_증명한다() {
        var rows = IntStream.rangeClosed(1, 1_000).mapToObj(i -> {
            var payment = new Payment("P" + i, "school", "A" + i, 100_000);
            var state = i <= 990 ? PAID : i <= 997 ? REJECTED : i <= 999 ? CHECKING : READY;
            return new Item(payment, state);
        }).toList();
        var report = new BatchReport("B", rows);
        var open = List.of(new Carry("P998", "운영팀", "조회 대기"),
                new Carry("P999", "운영팀", "응답 유실"),
                new Carry("P1000", "업무팀", "전송 대기"));
        var summary = ClosingSummary.of(report, 100_000_000, open);
        assertEquals(99_000_000, summary.amount(PAID));
        assertEquals(700_000, summary.amount(REJECTED));
        assertEquals(200_000, summary.amount(CHECKING));
        assertEquals(100_000, summary.amount(READY));
        assertEquals(open, summary.carry());
        assertThrows(IllegalArgumentException.class, () -> ClosingSummary.of(report, 1, open));
        assertThrows(IllegalArgumentException.class,
                () -> ClosingSummary.of(report, 100_000_000, open.subList(0, 2)));
    }

    @Test
    void 같은_거래의_두_상태나_이월_사유_누락은_허용하지_않는다() {
        var a = new Payment("P", "S", "A", 100);
        var report = new BatchReport("B", List.of(new Item(a, PAID), new Item(a, REJECTED)));
        assertThrows(IllegalArgumentException.class, () -> ClosingSummary.of(report, 200, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Carry("P", "담당자", " "));
    }
}
