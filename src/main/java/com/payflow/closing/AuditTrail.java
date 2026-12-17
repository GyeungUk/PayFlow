package com.payflow.closing;

import java.sql.*;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/** 이름·계좌·임의 메모를 받지 않고 가상 업무 번호와 사유 코드로 조사를 재구성한다. */
public final class AuditTrail {
    public enum Action { APPROVE, LOOKUP, CORRECT, RETRY }
    public enum Reason { APPROVAL_GRANTED, LOST_RESPONSE, BANK_CONFIRMED, NO_RECORD }
    public record Event(String school, String paymentId, String actor,
                        Instant at, Action action, Reason reason) {}
    private final String url;

    public AuditTrail(String url) throws SQLException {
        this.url = url;
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
            sql.execute("""
                    CREATE TABLE IF NOT EXISTS payout_audit (
                        seq BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                        school VARCHAR(64) NOT NULL, payment_id VARCHAR(128) NOT NULL,
                        actor VARCHAR(64) NOT NULL, event_time TIMESTAMP WITH TIME ZONE NOT NULL,
                        operation VARCHAR(16) NOT NULL, reason VARCHAR(32) NOT NULL
                    )
                    """);
        }
    }

    public void append(Event event) throws SQLException {
        if (event.school().isBlank() || event.paymentId().isBlank() || event.actor().isBlank()) {
            throw new IllegalArgumentException("기관, 지급 건, 행위자를 명시하세요.");
        }
        String sql = """
                INSERT INTO payout_audit(school, payment_id, actor, event_time, operation, reason)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (var db = DriverManager.getConnection(url); var insert = db.prepareStatement(sql)) {
            insert.setString(1, event.school());
            insert.setString(2, event.paymentId());
            insert.setString(3, event.actor());
            insert.setObject(4, event.at().atOffset(ZoneOffset.UTC));
            insert.setString(5, event.action().name());
            insert.setString(6, event.reason().name());
            insert.executeUpdate();
        }
    }

    public List<Event> read(String school, String paymentId) throws SQLException {
        String sql = """
                SELECT * FROM payout_audit WHERE school = ? AND payment_id = ?
                ORDER BY event_time, seq
                """;
        var history = new ArrayList<Event>();
        try (var db = DriverManager.getConnection(url); var query = db.prepareStatement(sql)) {
            query.setString(1, school);
            query.setString(2, paymentId);
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    history.add(new Event(school, paymentId, rows.getString("actor"),
                            rows.getObject("event_time", OffsetDateTime.class).toInstant(),
                            Action.valueOf(rows.getString("operation")),
                            Reason.valueOf(rows.getString("reason"))));
                }
            }
        }
        return List.copyOf(history);
    }
}
