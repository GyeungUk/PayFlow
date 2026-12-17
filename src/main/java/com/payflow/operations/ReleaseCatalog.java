package com.payflow.operations;

import java.sql.*;
import java.util.Objects;

/** 같은 DB를 사용하는 두 버전이 함께 동작할 때의 단계별 확장 실험. */
public final class ReleaseCatalog {
    private final String url;
    public ReleaseCatalog(String url) throws SQLException {
        this.url = url;
        execute("CREATE TABLE IF NOT EXISTS contracts (id VARCHAR PRIMARY KEY, won BIGINT NOT NULL CHECK(won>0))");
    }

    private void execute(String sql, Object... args) throws SQLException {
        try (var db = DriverManager.getConnection(url); var ps = db.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            ps.executeUpdate();
        }
    }

    public void oldWrite(String id, long won) throws SQLException {
        execute("INSERT INTO contracts(id,won) VALUES(?,?)", id, won);
    }

    public void expand() throws SQLException {
        execute("ALTER TABLE contracts ADD COLUMN IF NOT EXISTS policy VARCHAR");
    }

    public void newWrite(String id, long won, String policy) throws SQLException {
        if (policy == null || policy.isBlank()) throw new IllegalArgumentException();
        execute("INSERT INTO contracts(id,won,policy) VALUES(?,?,?)", id, won, policy);
    }

    public void backfill() throws SQLException {
        execute("UPDATE contracts SET policy='LEGACY' WHERE policy IS NULL");
    }

    public String policy(String id) throws SQLException {
        try (var db = DriverManager.getConnection(url);
             var ps = db.prepareStatement("SELECT policy FROM contracts WHERE id=?")) {
            ps.setString(1, id);
            try (var row = ps.executeQuery()) {
                if (!row.next()) throw new IllegalArgumentException(id);
                return Objects.requireNonNullElse(row.getString(1), "LEGACY");
            }
        }
    }

    public long total() throws SQLException {
        try (var db = DriverManager.getConnection(url); var ps = db.createStatement();
             var row = ps.executeQuery("SELECT SUM(won) FROM contracts")) {
            row.next();
            return row.getLong(1);
        }
    }
}
