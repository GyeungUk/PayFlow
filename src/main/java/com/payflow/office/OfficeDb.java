package com.payflow.office;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

record OfficeDb(String url) {
    interface Work<T> { T run(Connection c) throws SQLException; }
    interface Row<T> { T read(ResultSet r) throws SQLException; }

    <T> T transaction(Work<T> action) {
        try (var c = DriverManager.getConnection(url)) {
            c.setAutoCommit(false);
            try {
                T result = action.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException failure) {
                c.rollback();
                if (failure instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                    throw new Duplicate(sql);
                }
                throw failure;
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("업무 DB 처리 실패", failure);
        }
    }

    static final class Duplicate extends IllegalArgumentException {
        Duplicate(SQLException cause) { super("이미 등록된 업무 키입니다.", cause); }
    }

    void schema(String... statements) {
        transaction(c -> {
            for (var statement : statements) update(c, statement);
            return null;
        });
    }

    static int update(Connection c, String sql, Object... args) throws SQLException {
        try (var s = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) s.setObject(i + 1, args[i]);
            return s.executeUpdate();
        }
    }

    static <T> List<T> query(Connection c, String sql, Row<T> read, Object... args) throws SQLException {
        var rows = new ArrayList<T>();
        try (var s = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) s.setObject(i + 1, args[i]);
            try (var r = s.executeQuery()) {
                while (r.next()) rows.add(read.read(r));
            }
        }
        return List.copyOf(rows);
    }

    static String id(String s) {
        if (s == null || s.isBlank() || !s.equals(s.strip()) || s.length() > 128)
            throw new IllegalArgumentException("식별자를 확인하세요.");
        return s;
    }
}
