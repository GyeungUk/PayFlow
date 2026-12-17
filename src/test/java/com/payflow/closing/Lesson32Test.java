package com.payflow.closing;

import com.payflow.bank.Payment;
import com.payflow.recovery.BatchReport;
import com.payflow.recovery.BatchReport.Item;
import org.junit.jupiter.api.Test;
import java.util.List;
import static com.payflow.closing.Reconciliation.Kind.*;
import static com.payflow.recovery.BatchReport.State.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson32Test {
    static Item paid(String id, String account) {
        return new Item(new Payment(id, "school", account, 100_000), PAID);
    }

    @Test
    void 두_건_이십만_원이지만_서로_다른_지급이다() {
        var a = paid("P1", "A");
        var b = paid("P2", "B");
        var c = paid("P3", "A");
        var local = new BatchReport("B1", List.of(a, b));
        var bank = List.of(c, a);
        assertEquals(local.total(), bank.size());
        assertEquals(200_000, bank.stream().mapToLong(i -> i.payment().amount()).sum());

        var diff = Reconciliation.compare(local, bank);
        assertEquals(List.of(
                new Reconciliation.Difference("P2", LOCAL_ONLY, b, null),
                new Reconciliation.Difference("P3", BANK_ONLY, null, c)), diff);
        assertTrue(Reconciliation.compare(local, List.of(b, a)).isEmpty());
    }

    @Test
    void 중복_ID는_덮어쓰지_않고_미제출은_은행에_없어도_된다() {
        var row = paid("P1", "A");
        var ready = new BatchReport("B", List.of(new Item(row.payment(), READY)));
        assertTrue(Reconciliation.compare(ready, List.of()).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> Reconciliation.compare(ready, List.of(row, row)));
    }
}
