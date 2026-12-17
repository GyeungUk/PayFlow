package com.payflow.batch;

import com.payflow.bank.Bank;
import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import com.payflow.payout.PayoutService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import static com.payflow.batch.ScholarshipDemo.database;
import static com.payflow.payout.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class PayoutBatchTest {
    @Test
    void 장학금_천_건을_조회하고_다시_제출해도_유효한_학생만_한_번씩_받는다() {
        var bank = new JdbcBank(database());
        var run = ScholarshipDemo.simulate(bank, database());

        assertEquals(990, run.initial().count(PAID));
        assertEquals(7, run.initial().count(REJECTED));
        assertEquals(3, run.initial().count(CHECKING));
        assertEquals(120_000, run.beforeLookup());

        assertEquals(993, run.recovered().count(PAID));
        assertEquals(7, run.recovered().count(REJECTED));
        assertEquals(0, run.recovered().count(CHECKING));
        assertEquals(run.recovered(), run.replayed());

        long entries = 0;
        for (int i = 1; i <= 1_000; i++) {
            String id = "PAY-" + i;
            long posted = bank.entries(id);
            if (991 <= i && i <= 997) {
                assertEquals(REJECTED, run.replayed().byId().get(id), id);
                assertEquals(0, posted, id);
            } else {
                assertEquals(i >= 998 ? CHECKING : PAID,
                        run.initial().byId().get(id), id);
                assertEquals(PAID, run.replayed().byId().get(id), id);
                assertEquals(1, posted, id);
                assertEquals(120_000, bank.balance("STUDENT-" + i), id);
            }
            entries += posted;
        }
        assertEquals(993, entries);
        assertEquals(700_000, bank.balance("SCHOOL"));
    }

    @Test
    void 같은_학생과_금액이라도_지급_ID가_다르면_별개로_지급한다() {
        var bank = new JdbcBank(database());
        bank.open("A", 200_000);
        bank.open("B", 0);
        var batch = new PayoutBatch(new PayoutService(database(), bank));
        var merit = new Payment("MERIT", "A", "B", 100_000);
        var work = new Payment("WORK", "A", "B", 100_000);

        var report = batch.submit(List.of(merit, merit, work));

        assertEquals(2, report.count(PAID));
        assertEquals(200_000, bank.balance("B"));
        assertEquals(1, bank.entries("MERIT"));
        assertEquals(1, bank.entries("WORK"));
    }

    @Test
    void 명단에서_같은_ID의_금액이_다르면_지급을_시작하지_않는다() {
        var bank = new JdbcBank(database());
        bank.open("A", 200_000);
        bank.open("B", 0);
        var batch = new PayoutBatch(new PayoutService(database(), bank));
        var rows = List.of(new Payment("P", "A", "B", 100_000),
                new Payment("P", "A", "B", 200_000));

        assertThrows(IllegalArgumentException.class, () -> batch.submit(rows));
        assertEquals(0, bank.entries("P"));
        assertEquals(200_000, bank.balance("A"));
    }

    @Test
    void 은행에_내역이_없어도_일괄_조회는_재송금하지_않는다() {
        var bank = new Bank() {
            int sends;
            int lookups;

            public Result send(Payment payment) throws TimeoutException {
                sends++;
                throw new TimeoutException();
            }

            public Optional<Result> lookup(Payment payment) {
                lookups++;
                return Optional.empty();
            }
        };
        var batch = new PayoutBatch(new PayoutService(database(), bank));
        var payment = new Payment("P", "A", "B", 100_000);
        batch.submit(List.of(payment));

        var report = batch.reconcile(List.of("P", "P"));

        assertEquals(1, report.count(CHECKING));
        assertEquals(1, bank.sends);
        assertEquals(1, bank.lookups);
    }
}
