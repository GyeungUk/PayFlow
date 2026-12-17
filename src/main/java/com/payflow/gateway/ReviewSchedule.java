package com.payflow.gateway;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;

/** 미확정 거래의 조회 슬롯을 먼저 예약한다. 송금은 하지 않는다. */
public final class ReviewSchedule {
    public enum Decision { WAIT, LOOKUP, MANUAL }

    private final String url;
    private final IntSupplier jitter;

    public ReviewSchedule(String url) {
        this(url, () -> ThreadLocalRandom.current().nextInt(100));
    }

    ReviewSchedule(String url, IntSupplier jitter) {
        this.url = url;
        this.jitter = jitter;
        GatewayDb.ddl(url, """
                CREATE TABLE IF NOT EXISTS gw_review (
                    id VARCHAR(128) PRIMARY KEY,
                    attempts INTEGER NOT NULL,
                    next_at BIGINT NOT NULL)
                """);
    }

    public void add(String id) {
        GatewayDb.tx(url, db -> {
            try (var add = db.prepareStatement("INSERT INTO gw_review VALUES (?,0,0)")) {
                add.setString(1, id);
                add.executeUpdate();
            }
            return null;
        });
    }

    public Decision reserve(String id, long now) {
        return GatewayDb.tx(url, db -> {
            int attempts;
            try (var find = db.prepareStatement("SELECT * FROM gw_review WHERE id=? FOR UPDATE")) {
                find.setString(1, id);
                try (var row = find.executeQuery()) {
                    if (!row.next()) throw new IllegalArgumentException("미등록 건");
                    if (now < row.getLong("next_at")) return Decision.WAIT;
                    attempts = row.getInt("attempts");
                    if (attempts >= 3) return Decision.MANUAL;
                }
            }
            long delay = (1_000L << attempts) + jitter.getAsInt();
            try (var save = db.prepareStatement("""
                    UPDATE gw_review SET attempts=attempts+1, next_at=? WHERE id=?
                    """)) {
                save.setLong(1, Math.addExact(now, delay));
                save.setString(2, id);
                save.executeUpdate();
            }
            return Decision.LOOKUP;
        });
    }
}
