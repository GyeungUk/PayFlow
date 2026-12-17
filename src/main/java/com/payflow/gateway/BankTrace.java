package com.payflow.gateway;

import com.payflow.bank.Payment;
import com.payflow.bank.Result;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;

/** 은행 한 곳과 연결한 어댑터의 거래 참조와 시도 내역. */
public final class BankTrace {
    private final String url;

    public BankTrace(String jdbcUrl) {
        url = jdbcUrl;
        GatewayDb.ddl(url, """
                CREATE TABLE IF NOT EXISTS gw_orders (
                    id VARCHAR(128) PRIMARY KEY,
                    sender VARCHAR(128) NOT NULL, recipient VARCHAR(128) NOT NULL,
                    amount BIGINT NOT NULL, bank_ref VARCHAR(128) NOT NULL UNIQUE,
                    outcome VARCHAR(8) CHECK (CASE outcome WHEN 'PAID' THEN TRUE
                        WHEN 'REJECTED' THEN TRUE ELSE outcome IS NULL END))
                """, """
                CREATE TABLE IF NOT EXISTS gw_attempts (
                    attempt_id VARCHAR(128) PRIMARY KEY,
                    payment_id VARCHAR(128) NOT NULL REFERENCES gw_orders(id))
                """);
    }

    public void begin(Payment p, String attemptId, String bankRef) {
        if (attemptId.isBlank() || bankRef.isBlank()) throw new IllegalArgumentException();
        GatewayDb.tx(url, db -> {
            if (!matchesExisting(db, p, bankRef)) {
                try (var add = db.prepareStatement(
                        "INSERT INTO gw_orders VALUES (?,?,?,?,?,NULL)")) {
                    add.setString(1, p.id());
                    add.setString(2, p.from());
                    add.setString(3, p.to());
                    add.setLong(4, p.amount());
                    add.setString(5, bankRef);
                    add.executeUpdate();
                }
            }
            try (var add = db.prepareStatement("INSERT INTO gw_attempts VALUES (?,?)")) {
                add.setString(1, attemptId);
                add.setString(2, p.id());
                add.executeUpdate();
            }
            return null;
        });
    }

    private boolean matchesExisting(Connection db, Payment p, String ref) throws SQLException {
        try (var find = db.prepareStatement("SELECT * FROM gw_orders WHERE id=? FOR UPDATE")) {
            find.setString(1, p.id());
            try (var row = find.executeQuery()) {
                if (!row.next()) return false;
                var saved = new Payment(p.id(), row.getString("sender"),
                        row.getString("recipient"), row.getLong("amount"));
                if (!p.equals(saved) || !ref.equals(row.getString("bank_ref"))) {
                    throw new IllegalArgumentException("원거래 내용 또는 은행 참조 불일치");
                }
                return true;
            }
        }
    }

    public String paymentId(String attemptId) {
        return GatewayDb.tx(url, db -> {
            try (var find = db.prepareStatement(
                    "SELECT payment_id FROM gw_attempts WHERE attempt_id=?")) {
                find.setString(1, attemptId);
                try (var row = find.executeQuery()) {
                    if (!row.next()) throw new IllegalArgumentException("알 수 없는 시도");
                    return row.getString(1);
                }
            }
        });
    }

    public void complete(String attemptId, String bankRef, Result result) {
        Objects.requireNonNull(result);
        String id = paymentId(attemptId);
        GatewayDb.tx(url, db -> {
            try (var update = db.prepareStatement("""
                    UPDATE gw_orders SET outcome=? WHERE id=? AND bank_ref=?
                      AND (outcome IS NULL OR outcome=?)
                    """)) {
                update.setString(1, result.name());
                update.setString(2, id);
                update.setString(3, bankRef);
                update.setString(4, result.name());
                if (update.executeUpdate() == 0) {
                    throw new IllegalStateException("은행 참조나 확정 결과가 다릅니다.");
                }
            }
            return null;
        });
    }

    public Optional<Result> outcome(String paymentId) {
        return GatewayDb.tx(url, db -> {
            try (var select = db.prepareStatement("SELECT outcome FROM gw_orders WHERE id=?")) {
                select.setString(1, paymentId);
                try (var row = select.executeQuery()) {
                    if (!row.next()) throw new IllegalArgumentException("미등록 지급");
                    return Optional.ofNullable(row.getString(1)).map(Result::valueOf);
                }
            }
        });
    }
}
