package com.payflow.bank;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static com.payflow.bank.Result.PAID;
import static com.payflow.bank.Result.REJECTED;
import static org.junit.jupiter.api.Assertions.*;

class JdbcBankTest {
    private final String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    private final JdbcBank bank = new JdbcBank(url);
    private final Payment payment = new Payment("PAY-001", "school", "student", 100_000);

    @BeforeEach
    void 계좌_준비() {
        bank.open("school", 300_000);
        bank.open("student", 20_000);
    }

    @Test
    void 같은_지급을_두_번_보내도_한_번만_입금한다() {
        assertEquals(Optional.empty(), bank.lookup(payment));
        assertEquals(PAID, bank.send(payment));
        assertEquals(PAID, bank.send(payment));

        assertEquals(200_000, bank.balance("school"));
        assertEquals(120_000, bank.balance("student"));
        assertEquals(1, bank.entries("PAY-001"));
        assertEquals(Optional.of(PAID), bank.lookup(payment));
    }

    @Test
    void 지급_ID가_다르면_같은_학생에게_같은_금액을_더_보낼_수_있다() {
        var second = new Payment("PAY-002", "school", "student", 100_000);
        assertEquals(PAID, bank.send(payment));
        assertEquals(PAID, bank.send(second));
        assertEquals(100_000, bank.balance("school"));
        assertEquals(220_000, bank.balance("student"));
        assertEquals(1, bank.entries(second.id()));
    }

    @Test
    void 같은_ID로_금액이나_계좌를_바꾸면_이체와_조회_모두_거절한다() {
        bank.send(payment);
        for (var changed : new Payment[]{
                new Payment("PAY-001", "school", "student", 200_000),
                new Payment("PAY-001", "another", "student", 100_000),
                new Payment("PAY-001", "school", "another", 100_000)}) {
            assertThrows(IllegalArgumentException.class, () -> bank.send(changed));
            assertThrows(IllegalArgumentException.class, () -> bank.lookup(changed));
        }
        assertEquals(200_000, bank.balance("school"));
        assertEquals(120_000, bank.balance("student"));
    }

    @Test
    void 없는_계좌가_나중에_생겨도_원래_거절_결과를_돌려준다() {
        var absent = new Payment("PAY-003", "school", "new", 100_000);
        assertEquals(REJECTED, bank.send(absent));
        bank.open("new", 0);
        assertEquals(REJECTED, bank.send(absent));
        assertEquals(Optional.of(REJECTED), bank.lookup(absent));
        assertEquals(0, bank.entries(absent.id()));
        assertEquals(300_000, bank.balance("school"));
        assertEquals(0, bank.balance("new"));
    }

    @Test
    void 잔액_부족과_입금_범위_초과를_거절한다() {
        bank.open("full", Long.MAX_VALUE);
        var tooMuch = new Payment("large", "school", "student", 300_001);
        var overflow = new Payment("overflow", "school", "full", 1);
        assertEquals(REJECTED, bank.send(tooMuch));
        assertEquals(REJECTED, bank.send(overflow));
        assertEquals(300_000, bank.balance("school"));
        assertEquals(20_000, bank.balance("student"));
        assertEquals(Long.MAX_VALUE, bank.balance("full"));
    }

    @Test
    void 유효하지_않은_ID와_동일_계좌와_양수가_아닌_금액은_요청을_만들_수_없다() {
        assertThrows(IllegalArgumentException.class, () -> new Payment(" ", "a", "b", 1));
        assertThrows(IllegalArgumentException.class, () -> new Payment("id", null, "b", 1));
        assertThrows(IllegalArgumentException.class, () -> new Payment("id", "a", "b".repeat(129), 1));
        assertThrows(IllegalArgumentException.class, () -> new Payment("id", "a", "a", 1));
        assertThrows(IllegalArgumentException.class, () -> new Payment("id", "a", "b", 0));
        assertThrows(IllegalArgumentException.class, () -> new Payment("id", "a", "b", -1));
    }

    @Test
    void 출금_저장_후_입금_SQL이_실패하면_잔액과_지급_ID를_함께_롤백한다() throws SQLException {
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
            sql.execute("""
                    ALTER TABLE bank_accounts ADD CONSTRAINT block_deposit
                    CHECK (id <> 'student' OR balance <= 20000)
                    """);
            var error = assertThrows(IllegalStateException.class, () -> bank.send(payment));
            assertInstanceOf(SQLException.class, error.getCause());
            assertEquals(300_000, bank.balance("school"));
            assertEquals(20_000, bank.balance("student"));
            assertEquals(Optional.empty(), bank.lookup(payment));
            sql.execute("ALTER TABLE bank_accounts DROP CONSTRAINT block_deposit");
        }
        assertEquals(PAID, bank.send(payment));
        assertEquals(120_000, bank.balance("student"));
    }

    @Test
    void 파일_DB를_닫았다_열어도_입금을_반복하지_않는다(@TempDir Path dir) {
        String fileUrl = "jdbc:h2:file:" + dir.resolve("bank");
        var original = new JdbcBank(fileUrl);
        original.open("school", 300_000);
        original.open("student", 20_000);
        assertEquals(PAID, original.send(payment));

        var restarted = new JdbcBank(fileUrl);
        assertEquals(Optional.of(PAID), restarted.lookup(payment));
        assertEquals(PAID, restarted.send(payment));
        assertEquals(120_000, restarted.balance("student"));
        assertEquals(1, restarted.entries(payment.id()));
    }

    @Test
    void 다른_연결에서_같은_ID를_동시에_보내도_한_건만_기록한다() throws Exception {
        var results = race(payment, payment);
        assertEquals(PAID, results[0]);
        assertEquals(PAID, results[1]);
        assertEquals(200_000, bank.balance("school"));
        assertEquals(120_000, bank.balance("student"));
        assertEquals(1, bank.entries(payment.id()));
    }

    @Test
    void 한_건만_지급할_수_있는_잔액에_두_요청이_동시에_들어오면_하나만_성공한다() throws Exception {
        bank.open("other", 0);
        var first = new Payment("A", "school", "student", 200_000);
        var second = new Payment("B", "school", "other", 200_000);
        var results = race(first, second);
        assertEquals(1, Stream.of(results).filter(PAID::equals).count());
        assertEquals(1, Stream.of(results).filter(REJECTED::equals).count());
        assertEquals(100_000, bank.balance("school"));
        assertEquals(220_000, bank.balance("student") + bank.balance("other"));
    }

    @Test
    void 서로_반대_방향의_이체도_두_건_모두_반영한다() throws Exception {
        var reverse = new Payment("return", "student", "school", 10_000);
        assertArrayEquals(new Result[]{PAID, PAID}, race(payment, reverse));
        assertEquals(210_000, bank.balance("school"));
        assertEquals(110_000, bank.balance("student"));
    }

    private Result[] race(Payment first, Payment second) throws Exception {
        var other = new JdbcBank(url);
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return bank.send(first);
            });
            var right = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return other.send(second);
            });
            return new Result[]{left.get(10, TimeUnit.SECONDS), right.get(10, TimeUnit.SECONDS)};
        }
    }
}
