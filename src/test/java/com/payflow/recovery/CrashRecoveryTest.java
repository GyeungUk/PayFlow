package com.payflow.recovery;

import com.payflow.bank.Bank;
import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static com.payflow.recovery.CrashWorker.BATCH_ID;
import static org.junit.jupiter.api.Assertions.*;

class CrashRecoveryTest {
    @Test
    void JVM이_500번째_입금_직후_종료돼도_원본_명단_없이_천_건을_복구한다(
            @TempDir Path dir) throws Exception {
        String bankUrl = "jdbc:h2:file:" + dir.resolve("bank");
        String payoutUrl = "jdbc:h2:file:" + dir.resolve("payout");
        runUntilCrash(dir, bankUrl, payoutUrl);

        // 자식 JVM의 메모리와 연결은 사라졌다. 두 파일과 묶음 ID만 사용한다.
        try (var bankFile = DriverManager.getConnection(bankUrl + ";IFEXISTS=TRUE");
             var payoutFile = DriverManager.getConnection(payoutUrl + ";IFEXISTS=TRUE")) {
            var bank = new JdbcBank(bankUrl);
            var calls = new RecordingBank(bank);
            var batch = new DurableBatch(payoutUrl, calls);
            BatchReport stopped = batch.inspect(BATCH_ID);
            assertEquals(1_000, stopped.total());
            assertEquals(499, stopped.paid());
            assertEquals(1, stopped.checking());
            assertEquals(500, stopped.ready());
            assertEquals(0, stopped.rejected());
            assertEquals(50_000_000, bank.balance("SCHOOL"));
            assertEquals(120_000, bank.balance("STUDENT-500"));
            assertEquals(1, bank.entries("PAY-500"));
            assertEquals(20_000, bank.balance("STUDENT-501"));
            assertTrue(calls.sent.isEmpty());
            assertTrue(calls.lookedUp.isEmpty());

            BatchReport recovered = batch.resume(BATCH_ID);
            assertEquals(1_000, recovered.paid());
            assertEquals(0, recovered.ready());
            assertEquals(0, recovered.checking());
            assertEquals(0, recovered.rejected());
            assertEquals(List.of("PAY-500"), calls.lookedUp);
            var remaining = IntStream.rangeClosed(501, 1_000)
                    .mapToObj(i -> "PAY-" + i).toList();
            assertEquals(remaining, calls.sent);

            // 다시 실행해도 은행을 호출하거나 원장을 바꾸면 안 된다.
            assertEquals(1_000, batch.resume(BATCH_ID).paid());
            assertEquals(1, calls.lookedUp.size());
            assertEquals(500, calls.sent.size());
            assertEquals(0, bank.balance("SCHOOL"));
            for (int i = 1; i <= 1_000; i++) {
                assertEquals(1, bank.entries("PAY-" + i), "PAY-" + i);
                assertEquals(120_000, bank.balance("STUDENT-" + i), "STUDENT-" + i);
            }
            System.out.printf("종료 직후 · 완료 %d건 · 확인 중 %d건 · 미제출 %d건%n",
                    stopped.paid(), stopped.checking(), stopped.ready());
            System.out.printf("복구 · 조회 %d건 · 신규 송금 %d건 · 완료 %d건 · 학교 잔액 %,d원%n",
                    calls.lookedUp.size(), calls.sent.size(), recovered.paid(), bank.balance("SCHOOL"));
        }
    }

    private static void runUntilCrash(Path dir, String bankUrl, String payoutUrl) throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        String classpath = String.join(File.pathSeparator, location(CrashWorker.class),
                location(DurableBatch.class), location(org.h2.Driver.class));
        Path log = dir.resolve("worker.log");
        Process child = new ProcessBuilder(java.toString(), "-cp", classpath,
                CrashWorker.class.getName(), bankUrl, payoutUrl)
                .directory(dir.toFile()).redirectErrorStream(true).redirectOutput(log.toFile())
                .start();
        try {
            assertTrue(child.waitFor(120, TimeUnit.SECONDS), "지급 JVM 실행 시간 초과");
            assertEquals(CrashWorker.CRASH_EXIT, child.exitValue(), Files.readString(log));
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly();
                assertTrue(child.waitFor(10, TimeUnit.SECONDS), "지급 JVM 종료 시간 초과");
            }
        }
    }

    private static String location(Class<?> type) throws URISyntaxException {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    private static final class RecordingBank implements Bank {
        private final JdbcBank bank;
        private final List<String> sent = new ArrayList<>();
        private final List<String> lookedUp = new ArrayList<>();

        RecordingBank(JdbcBank bank) {
            this.bank = bank;
        }

        @Override
        public Result send(Payment payment) {
            sent.add(payment.id());
            return bank.send(payment);
        }

        @Override
        public Optional<Result> lookup(Payment payment) {
            lookedUp.add(payment.id());
            return bank.lookup(payment);
        }
    }
}
