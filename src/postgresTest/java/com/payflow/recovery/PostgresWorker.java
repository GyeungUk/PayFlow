package com.payflow.recovery;

import com.payflow.bank.Bank;
import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;

// 각 JVM은 독립적인 은행/지급 서비스 객체를 만든다. 파일은 동기화와 호출 횟수 검증에만 쓴다.
public final class PostgresWorker implements Bank {
    static final int WORKERS = 4;
    static final String BATCH = "scholarship";

    private final JdbcBank bank = new JdbcBank(url("bank"));
    private final Path dir;
    private final String worker;

    private PostgresWorker(Path dir, String worker) {
        this.dir = dir;
        this.worker = worker;
    }

    public static void main(String[] args) {
        var worker = new PostgresWorker(Path.of(args[0]), args[1]);
        var batch = new DurableBatch(url("payout"), worker);
        worker.barrier("ready");
        batch.resume(BATCH);
    }

    @Override
    public Result send(Payment payment) {
        Path calls = dir.resolve(worker + ".calls");
        // 각자 한 건을 확보한 뒤에만 출금을 시작해 같은 학교 계좌를 두고 경합시킨다.
        if (Files.notExists(calls)) {
            barrier("claimed");
        }
        try {
            Files.writeString(calls, payment.id() + "\n", CREATE, APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bank.send(payment);
    }

    @Override
    public Optional<Result> lookup(Payment payment) {
        return bank.lookup(payment);
    }

    private void barrier(String phase) {
        try {
            Files.createFile(dir.resolve(phase + worker));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            while (!IntStream.range(0, WORKERS).allMatch(n -> Files.exists(dir.resolve(phase + n)))) {
                if (System.nanoTime() >= deadline) {
                    throw new IllegalStateException("다른 JVM 대기 시간 초과 " + phase);
                }
                Thread.sleep(20);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    static String url(String schema) {
        var env = System.getenv();
        String port = env.get("PAYFLOW_TEST_PG_PORT");
        if (port == null) {
            throw new IllegalStateException("scripts/test-postgres.sh로 실행하세요.");
        }
        return "jdbc:postgresql://127.0.0.1:" + Integer.parseInt(port) + "/postgres"
                + "?currentSchema=" + schema + "&connectTimeout=5&socketTimeout=20"
                + "&user=" + env.get("PAYFLOW_TEST_PG_USER")
                + "&password=" + env.get("PAYFLOW_TEST_PG_PASSWORD");
    }
}
