package com.payflow.operations;

import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.LongStream;

/** 계좌 행 경합을 분리해 측정하는 H2 실험. 학생별 1원 지급을 원장에 남긴다. */
public final class PaymentLoad {
    public record Sample(long elapsed, long connection, long lockedRead) {}
    public record Trial(int rows, int workers, int schools, long duration, List<Sample> samples,
                        long posted, long available) {
        public Trial { samples = List.copyOf(samples); }

        public long p95(LongStream values) {
            long[] sorted = values.sorted().toArray();
            return sorted[(int) Math.ceil(sorted.length * .95) - 1];
        }

        public String summary() {
            return String.format(Locale.ROOT,
                    "rows=%d workers=%d schools=%d tx/s=%.1f p95_us=%d connect95_us=%d lockRead95_us=%d",
                    rows, workers, schools, rows * 1e9 / duration,
                    p95(samples.stream().mapToLong(Sample::elapsed)) / 1000,
                    p95(samples.stream().mapToLong(Sample::connection)) / 1000,
                    p95(samples.stream().mapToLong(Sample::lockedRead)) / 1000);
        }
    }

    public static Trial run(int rows, int workers, int schools) throws Exception {
        if (rows < 1 || workers < 1 || schools < 1 || rows % schools != 0 || workers > 32)
            throw new IllegalArgumentException("학교별 금액을 동일하게 배분해야 합니다.");
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";LOCK_TIMEOUT=15000";
        try (Connection keep = DriverManager.getConnection(url); var sql = keep.createStatement();
             var pool = Executors.newFixedThreadPool(workers)) {
            sql.execute("CREATE TABLE funds (id INT PRIMARY KEY, won BIGINT CHECK (won >= 0))");
            sql.execute("CREATE TABLE posts (id INT PRIMARY KEY, school INT, won INT)");
            for (int s = 0; s < schools; s++)
                sql.executeUpdate("INSERT INTO funds VALUES (" + s + "," + rows / schools + ")");
            var start = new CyclicBarrier(workers + 1);
            var jobs = new ArrayList<Future<List<Sample>>>();
            for (int w = 0; w < workers; w++) {
                int first = w;
                jobs.add(pool.submit(() -> {
                    var samples = new ArrayList<Sample>();
                    start.await(10, TimeUnit.SECONDS);
                    for (int i = first; i < rows; i += workers)
                        samples.add(post(url, i, i % schools));
                    return samples;
                }));
            }
            var samples = new ArrayList<Sample>(rows);
            long begin = System.nanoTime();
            start.await(10, TimeUnit.SECONDS);
            for (var job : jobs) samples.addAll(job.get(120, TimeUnit.SECONDS));
            long duration = System.nanoTime() - begin;
            try (var rs = sql.executeQuery("""
                    SELECT COUNT(*), SUM(won), (SELECT SUM(won) FROM funds),
                      COUNT(CASE WHEN school <> MOD(id, %d) OR won <> 1 THEN 1 END) FROM posts
                    """.formatted(schools))) {
                rs.next();
                if (rs.getLong(1) != rows || rs.getLong(4) != 0)
                    throw new IllegalStateException("지급 명세 검증 실패");
                return new Trial(rows, workers, schools, duration, samples, rs.getLong(2), rs.getLong(3));
            }
        }
    }

    private static Sample post(String url, int id, int school) throws SQLException {
        long begin = System.nanoTime();
        try (Connection db = DriverManager.getConnection(url)) {
            long connected = System.nanoTime();
            db.setAutoCommit(false);
            try (var read = db.prepareStatement("SELECT won FROM funds WHERE id=? FOR UPDATE");
                 var debit = db.prepareStatement("UPDATE funds SET won=won-1 WHERE id=?");
                 var credit = db.prepareStatement("INSERT INTO posts VALUES (?, ?, 1)")) {
                read.setInt(1, school);
                long beforeRead = System.nanoTime();
                try (var rs = read.executeQuery()) {
                    if (!rs.next() || rs.getLong(1) < 1) throw new SQLException("잔액 부족");
                }
                long afterRead = System.nanoTime();
                debit.setInt(1, school);
                debit.executeUpdate();
                credit.setInt(1, id);
                credit.setInt(2, school);
                credit.executeUpdate();
                db.commit();
                return new Sample(System.nanoTime() - begin, connected - begin, afterRead - beforeRead);
            } catch (SQLException e) {
                db.rollback();
                throw e;
            }
        }
    }
}
