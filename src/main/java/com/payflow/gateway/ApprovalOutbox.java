package com.payflow.gateway;

import com.payflow.bank.Payment;
import com.payflow.recovery.DurableBatch;

import java.util.ArrayList;
import java.util.List;

/** 승인과 전달할 내용을 한 트랜잭션으로 저장한다. 전달은 중복될 수 있다. */
public final class ApprovalOutbox {
    private final String url;

    public ApprovalOutbox(String jdbcUrl) {
        url = jdbcUrl;
        GatewayDb.ddl(url, """
                CREATE TABLE IF NOT EXISTS gw_approval (
                    batch_id VARCHAR(128) PRIMARY KEY, approver VARCHAR(128) NOT NULL)
                """, """
                CREATE TABLE IF NOT EXISTS gw_events (
                    batch_id VARCHAR(128) PRIMARY KEY REFERENCES gw_approval(batch_id),
                    delivered BOOLEAN DEFAULT FALSE NOT NULL)
                """, """
                CREATE TABLE IF NOT EXISTS gw_rows (
                    batch_id VARCHAR(128) NOT NULL REFERENCES gw_events(batch_id),
                    seq INTEGER NOT NULL, id VARCHAR(128) NOT NULL UNIQUE,
                    sender VARCHAR(128) NOT NULL, recipient VARCHAR(128) NOT NULL,
                    amount BIGINT NOT NULL, PRIMARY KEY(batch_id,seq))
                """);
    }

    public void approve(String batchId, String approver, List<Payment> rows) {
        var payments = List.copyOf(rows);
        if (batchId.isBlank() || approver.isBlank() || payments.isEmpty()) {
            throw new IllegalArgumentException("승인 근거 부족");
        }
        GatewayDb.tx(url, db -> {
            try (var save = db.prepareStatement("INSERT INTO gw_approval VALUES (?,?)");
                 var emit = db.prepareStatement("INSERT INTO gw_events (batch_id) VALUES (?)");
                 var item = db.prepareStatement("INSERT INTO gw_rows VALUES (?,?,?,?,?,?)")) {
                save.setString(1, batchId);
                save.setString(2, approver);
                save.executeUpdate();
                emit.setString(1, batchId);
                emit.executeUpdate();
                for (int n = 0; n < payments.size(); n++) {
                    Payment p = payments.get(n);
                    item.setString(1, batchId);
                    item.setInt(2, n);
                    item.setString(3, p.id());
                    item.setString(4, p.from());
                    item.setString(5, p.to());
                    item.setLong(6, p.amount());
                    item.addBatch();
                }
                item.executeBatch();
            }
            return null;
        });
    }

    public List<String> pending() {
        return GatewayDb.tx(url, db -> {
            try (var q = db.createStatement();
                 var r = q.executeQuery("SELECT batch_id FROM gw_events WHERE NOT delivered ORDER BY batch_id")) {
                List<String> ids = new ArrayList<>();
                while (r.next()) ids.add(r.getString(1));
                return List.copyOf(ids);
            }
        });
    }

    public void deliver(String batchId, DurableBatch batch) {
        List<Payment> rows = GatewayDb.tx(url, db -> {
            try (var q = db.prepareStatement("SELECT * FROM gw_rows WHERE batch_id=? ORDER BY seq")) {
                q.setString(1, batchId);
                try (var r = q.executeQuery()) {
                    var saved = new ArrayList<Payment>();
                    while (r.next()) {
                        saved.add(new Payment(r.getString("id"), r.getString("sender"),
                                r.getString("recipient"), r.getLong("amount")));
                    }
                    if (saved.isEmpty()) throw new IllegalArgumentException("미승인 명단");
                    return saved;
                }
            }
        });
        batch.register(batchId, rows);
        GatewayDb.tx(url, db -> {
            try (var mark = db.prepareStatement("UPDATE gw_events SET delivered=TRUE WHERE batch_id=?")) {
                mark.setString(1, batchId);
                mark.executeUpdate();
            }
            return null;
        });
    }
}
