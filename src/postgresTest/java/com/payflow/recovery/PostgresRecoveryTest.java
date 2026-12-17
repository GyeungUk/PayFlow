package com.payflow.recovery;

import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static com.payflow.recovery.PostgresWorker.*;
import static org.junit.jupiter.api.Assertions.*;

class PostgresRecoveryTest {
    @Test
    void 네_JVM이_같은_명단을_재개해도_지급액은_잔액을_넘지_않는다(@TempDir Path dir)
            throws Exception {
        try (var db = DriverManager.getConnection(url("public")); var sql = db.createStatement()) {
            sql.execute("CREATE SCHEMA bank");
            sql.execute("CREATE SCHEMA payout");
        }
        var bank = new JdbcBank(url("bank"));
        var batch = new DurableBatch(url("payout"), bank);
        var rows = IntStream.rangeClosed(1, 64)
                .mapToObj(i -> new Payment("PAY-" + i, "school", "student-" + i, 100_000))
                .toList();
        bank.open("school", 6_000_000);
        rows.forEach(row -> bank.open(row.to(), 20_000));
        batch.register(BATCH, rows);
        assertEquals(64, batch.inspect(BATCH).ready());

        runWorkers(dir);

        var calls = new ArrayList<String>();
        for (int i = 0; i < WORKERS; i++) {
            var ids = Files.readAllLines(dir.resolve(i + ".calls"));
            assertFalse(ids.isEmpty(), "각 JVM이 한 건 이상 처리해야 합니다.");
            calls.addAll(ids);
        }
        assertEquals(64, calls.size());
        var sentIds = new HashSet<>(calls);
        assertEquals(64, sentIds.size());

        var report = batch.inspect(BATCH);
        assertEquals(64, report.total());
        assertEquals(60, report.paid());
        assertEquals(4, report.rejected());
        assertEquals(0, report.checking() + report.ready());
        assertEquals(report, batch.resume(BATCH));
        assertEquals(0, bank.balance("school"));

        // 누가 먼저 성공하는지는 정하지 않고, 지급별 결과와 실제 잔액을 대조한다.
        int paid = 0;
        for (var item : report.items()) {
            Payment row = item.payment();
            assertTrue(sentIds.contains(row.id()), row.id());
            boolean posted = bank.lookup(row).orElseThrow() == Result.PAID;
            assertEquals(posted ? BatchReport.State.PAID : BatchReport.State.REJECTED,
                    item.state(), row.id());
            assertEquals(posted ? 1 : 0, bank.entries(row.id()), row.id());
            assertEquals(posted ? 120_000 : 20_000, bank.balance(row.to()), row.id());
            if (posted) paid++;
        }
        assertEquals(report.paid(), paid);
        System.out.printf("JVM %d개 · 송금 호출 %d회 · 완료 %d건 · 거절 %d건 · 학교 잔액 0원%n",
                WORKERS, calls.size(), paid, report.rejected());
    }

    private static void runWorkers(Path dir) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String cp = String.join(File.pathSeparator, location(PostgresWorker.class),
                location(DurableBatch.class), location(org.postgresql.Driver.class));
        var children = new ArrayList<Process>();
        try {
            for (int i = 0; i < WORKERS; i++) {
                children.add(new ProcessBuilder(java, "-cp", cp, PostgresWorker.class.getName(),
                        dir.toString(), Integer.toString(i))
                        .redirectErrorStream(true)
                        .redirectOutput(dir.resolve(i + ".log").toFile()).start());
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
            for (int i = 0; i < children.size(); i++) {
                var child = children.get(i);
                assertTrue(child.waitFor(deadline - System.nanoTime(), TimeUnit.NANOSECONDS),
                        "JVM 실행 시간 초과 " + i);
                assertEquals(0, child.exitValue(), Files.readString(dir.resolve(i + ".log")));
            }
        } finally {
            children.stream().filter(Process::isAlive).forEach(Process::destroyForcibly);
            for (Process child : children) {
                child.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private static String location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
}
