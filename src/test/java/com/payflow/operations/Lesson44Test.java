package com.payflow.operations;

import com.payflow.bank.Payment;
import org.junit.jupiter.api.Test;
import java.util.List;
import static com.payflow.bank.Result.*;
import static com.payflow.operations.ShadowRun.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson44Test {
    @Test void 보류금과_지급정지_규칙을_빠뜨린_후보를_잡는다() {
        var rows = List.of(
                new Input(payment("A"), 100_000, 0, false),
                new Input(payment("B"), 100_000, 1, false),
                new Input(payment("C"), 120_000, 0, true));
        var diff = compare(rows, x ->
                x.balance() >= x.payment().amount() ? PAID : REJECTED);
        assertEquals(List.of(new Difference("B", REJECTED, PAID),
                new Difference("C", REJECTED, PAID)), diff);

        var fixed = compare(rows, x -> x.frozen() ||
                x.payment().amount() > x.balance() - x.held() ? REJECTED : PAID);
        assertTrue(fixed.isEmpty());
    }

    private Payment payment(String id) {
        return new Payment(id, "school", "student-" + id, 100_000);
    }
}
