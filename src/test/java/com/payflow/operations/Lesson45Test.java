package com.payflow.operations;

import com.payflow.bank.*;
import com.payflow.payout.*;
import com.payflow.recovery.DurableBatch;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.TimeoutException;
import static org.junit.jupiter.api.Assertions.*;

class Lesson45Test {
    @Test void 신버전이_응답을_잃고_구버전이_조회로_완료한다() {
        var db = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        var ledger = new JdbcBank("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        ledger.open("school", 300_000);
        ledger.open("student", 20_000);
        var p = new Payment("P45", "school", "student", 100_000);
        class Cut implements Bank {
            int sends;
            public Result send(Payment row) throws TimeoutException {
                sends++;
                ledger.send(row);
                throw new TimeoutException("입금 직후 통신 중단");
            }
            public Optional<Result> lookup(Payment row) { return ledger.lookup(row); }
        }
        var cut = new Cut();
        var next = new DurableBatch(db, cut);
        next.register("B45", List.of(p));
        assertEquals(1, next.resume("B45").checking());
        assertEquals(120_000, ledger.balance("student"));

        // 구버전은 명단 기능을 모른다. 같은 지급 테이블에서 미확정 건을 읽는다.
        var old = new PayoutService(db, cut);
        assertEquals(List.of(p), old.pending());
        assertEquals(Status.PAID, old.reconcile(p.id()));
        assertEquals(Status.PAID, old.submit(p));
        assertEquals(1, cut.sends);
        assertEquals(1, next.resume("B45").paid());
        assertEquals(1, ledger.entries("P45"));
        assertEquals(200_000, ledger.balance("school"));
    }
}
