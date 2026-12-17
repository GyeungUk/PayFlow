package com.payflow.recovery;

import com.payflow.bank.Bank;
import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import com.payflow.payout.PayoutService;
import com.payflow.payout.Status;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

class DurableBatchTest {
    private final String url = memory();
    private final JdbcBank bank = new JdbcBank(memory());
    private final DurableBatch batches = new DurableBatch(url, bank);
    private final Payment a = new Payment("P2", "school", "a", 100);
    private final Payment b = new Payment("P1", "school", "b", 200);

    DurableBatchTest() {
        bank.open("school", 300);
        bank.open("a", 0);
        bank.open("b", 0);
    }

    private static String memory() {
        return "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    }

    @Test
    void 등록만으로_송금하지_않고_다른_서비스에서_미완료_명단을_찾는다() {
        batches.register("B", List.of(a, b));
        batches.register("B", List.of(a, b));
        assertEquals(300, bank.balance("school"));
        assertTrue(bank.lookup(a).isEmpty());
        var restarted = new DurableBatch(url, bank);
        assertEquals(List.of("B"), restarted.unfinished());
        assertEquals(2, restarted.inspect("B").ready());
        assertEquals(List.of(a, b), restarted.inspect("B").items().stream()
                .map(BatchReport.Item::payment).toList());
        assertEquals(2, restarted.resume("B").paid());
        restarted.register("B", List.of(a, b));
        assertTrue(restarted.unfinished().isEmpty());
        assertEquals(0, bank.balance("school"));
    }

    @Test
    void 같은_묶음의_순서와_내용을_고정한다() {
        batches.register("B", List.of(a, b));
        assertThrows(IllegalArgumentException.class, () -> batches.register("B", List.of(b, a)));
        var changed = new Payment(a.id(), a.from(), a.to(), 150);
        assertThrows(IllegalArgumentException.class, () -> batches.register("B", List.of(changed, b)));
        assertThrows(IllegalArgumentException.class, () -> batches.register("B", List.of(a)));
        assertEquals(2, batches.inspect("B").ready());
        assertEquals(300, bank.balance("school"));
    }

    @Test
    void 다른_명단과_지급_ID가_충돌하면_명단_전체를_롤백한다() {
        batches.register("A", List.of(a));
        assertThrows(IllegalArgumentException.class, () -> batches.register("B", List.of(b, a)));
        assertThrows(IllegalArgumentException.class, () -> batches.inspect("B"));
        assertEquals(List.of("A"), batches.unfinished());
        // 앞서 삽입한 P1도 취소됐어야 다른 명단에서 다시 쓸 수 있다.
        batches.register("C", List.of(b));
        assertEquals(List.of("A", "C"), batches.unfinished());
    }

    @Test
    void 하나의_명단_안에서는_지급_ID를_반복할_수_없다() {
        assertThrows(IllegalArgumentException.class, () -> batches.register("", List.of(a)));
        assertThrows(IllegalArgumentException.class, () -> batches.register("B", List.of()));
        assertThrows(IllegalArgumentException.class, () -> batches.register("B", List.of(a, a)));
        assertTrue(batches.unfinished().isEmpty());
    }

    @Test
    void 서로_다른_서비스가_같은_명단을_동시에_등록해도_한_명단만_남는다() throws Exception {
        var other = new DurableBatch(url, bank);
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var jobs = List.of(batches, other).stream().map(service -> pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                service.register("B", List.of(a, b));
                return service.inspect("B");
            })).toList();
            for (var job : jobs) assertEquals(2, job.get(10, TimeUnit.SECONDS).ready());
        }
        assertEquals(List.of("B"), batches.unfinished());
        assertEquals(300, bank.balance("school"));
    }

    @Test
    void 다른_내용의_단건_지급을_완료로_잘못_읽지_않는다() {
        batches.register("B", List.of(a, b));
        var wrong = new Payment(b.id(), b.from(), "a", 10);
        new PayoutService(url, bank).submit(wrong);
        assertTrue(batches.unfinished().contains("B"));
        assertThrows(IllegalStateException.class, () -> batches.resume("B"));
        assertTrue(bank.lookup(a).isEmpty());
    }

    @Test
    void 은행에_도착하기_전에_끊겨도_조회와_명시적_재시도를_구분한다() {
        class UnstableBank implements Bank {
            int sends;
            boolean failLookup = true;

            public Result send(Payment p) throws TimeoutException {
                if (++sends == 1) throw new TimeoutException();
                return bank.send(p);
            }

            public Optional<Result> lookup(Payment p) throws TimeoutException {
                if (failLookup) throw new TimeoutException();
                return bank.lookup(p);
            }
        }
        var network = new UnstableBank();
        var service = new DurableBatch(url, network);
        service.register("B", List.of(a));
        assertThrows(IllegalStateException.class, () -> service.retry("B", a.id()));
        assertEquals(1, service.resume("B").checking());
        assertEquals(Status.CHECKING, service.retry("B", a.id()));
        network.failLookup = false;
        assertEquals(1, service.resume("B").checking());
        assertEquals(1, network.sends);
        assertTrue(bank.lookup(a).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.retry("B", b.id()));
        assertEquals(Status.PAID, service.retry("B", a.id()));
        assertEquals(Status.PAID, service.retry("B", a.id()));
        assertEquals(2, network.sends);
        assertEquals(1, bank.entries(a.id()));
        assertTrue(service.unfinished().isEmpty());
    }

    @Test
    void 거절은_재개해도_그대로_남고_후속_지급은_계속한다() {
        var unknown = new Payment("bad", "school", "missing", 100);
        batches.register("B", List.of(unknown, a));
        BatchReport report = batches.resume("B");
        assertEquals(1, report.rejected());
        assertEquals(1, report.paid());
        bank.open("missing", 0);
        assertEquals(report, batches.resume("B"));
        assertEquals(0, bank.entries("bad"));
        assertTrue(batches.unfinished().isEmpty());
    }

    @Test
    void 명단_등록_후_상태_제약이_유효하다() throws SQLException {
        batches.register("B", List.of(a));
        batches.resume("B");
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
            assertThrows(SQLException.class, () -> sql.executeUpdate("UPDATE payouts SET status = 'OTHER'"));
        }
        assertEquals(1, batches.inspect("B").paid());
    }
}
