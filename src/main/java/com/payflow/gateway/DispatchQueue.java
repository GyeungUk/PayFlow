package com.payflow.gateway;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class DispatchQueue {
    public record Scan(List<String> ids, int statements) {}
    public record Lease(String id, long generation) {}

    private final String url;

    public DispatchQueue(String jdbcUrl) {
        url = jdbcUrl;
        GatewayDb.ddl(url, """
                CREATE TABLE IF NOT EXISTS gw_queue (
                    seq INTEGER PRIMARY KEY,
                    id VARCHAR(128) UNIQUE NOT NULL,
                    generation BIGINT DEFAULT 0 NOT NULL,
                    valid_until BIGINT DEFAULT 0 NOT NULL,
                    done BOOLEAN DEFAULT FALSE NOT NULL)
                """);
    }

    public void enqueue(List<String> ids) {
        GatewayDb.tx(url, db -> {
            try (var insert = db.prepareStatement("INSERT INTO gw_queue (seq,id) VALUES (?,?)")) {
                for (int index = 0; index < ids.size(); index++) {
                    insert.setInt(1, index);
                    insert.setString(2, ids.get(index));
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            return null;
        });
    }

    /** 고정된 한 명단에서 페이지 조회 횟수만 센다. */
    public Scan scan(int worker, int workers, int size, boolean split) {
        if (worker < 0 || worker >= workers || size < 1) throw new IllegalArgumentException();
        String filter = split ? " AND MOD(seq, ?) = ?" : "";
        String sql = "SELECT seq, id FROM gw_queue WHERE seq > ?"
                + filter + " ORDER BY seq LIMIT ?";
        return GatewayDb.tx(url, db -> {
            var ids = new ArrayList<String>();
            int cursor = -1;
            int statements = 0;
            try (var query = db.prepareStatement(sql)) {
                while (true) {
                    query.setInt(1, cursor);
                    if (split) {
                        query.setInt(2, workers);
                        query.setInt(3, worker);
                    }
                    query.setInt(split ? 4 : 2, size);
                    int count = 0;
                    statements++;
                    try (var rows = query.executeQuery()) {
                        while (rows.next()) {
                            cursor = rows.getInt(1);
                            if (cursor % workers == worker) ids.add(rows.getString(2));
                            count++;
                        }
                    }
                    if (count < size) break;
                }
            }
            return new Scan(List.copyOf(ids), statements);
        });
    }

    /** now와 duration은 같은 시간 기준의 밀리초다. */
    public Optional<Lease> claim(String id, long now, long duration) {
        if (now < 0 || duration <= 0) throw new IllegalArgumentException();
        return GatewayDb.tx(url, db -> {
            try (var take = db.prepareStatement("""
                    UPDATE gw_queue SET generation=generation+1, valid_until=?
                    WHERE id=? AND NOT done AND valid_until<=?
                    """)) {
                take.setLong(1, Math.addExact(now, duration));
                take.setString(2, id);
                take.setLong(3, now);
                if (take.executeUpdate() == 0) return Optional.empty();
            }
            try (var find = db.prepareStatement("SELECT generation FROM gw_queue WHERE id=?")) {
                find.setString(1, id);
                try (var row = find.executeQuery()) {
                    if (!row.next()) throw new IllegalStateException();
                    return Optional.of(new Lease(id, row.getLong(1)));
                }
            }
        });
    }

    public boolean finish(Lease lease, long now) {
        return GatewayDb.tx(url, db -> {
            try (var done = db.prepareStatement("""
                    UPDATE gw_queue SET done=TRUE
                    WHERE id=? AND generation=? AND NOT done AND valid_until>?
                    """)) {
                done.setString(1, lease.id());
                done.setLong(2, lease.generation());
                done.setLong(3, now);
                return done.executeUpdate() == 1;
            }
        });
    }
}
