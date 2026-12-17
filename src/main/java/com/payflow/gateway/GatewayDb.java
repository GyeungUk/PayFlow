package com.payflow.gateway;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

final class GatewayDb {
    @FunctionalInterface
    interface Work<T> {
        T run(Connection db) throws SQLException;
    }

    static <T> T tx(String url, Work<T> work) {
        try (var db = DriverManager.getConnection(url)) {
            db.setAutoCommit(false);
            try {
                T value = work.run(db);
                db.commit();
                return value;
            } catch (RuntimeException | SQLException failure) {
                db.rollback();
                throw failure;
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("게이트웨이 저장 실패", failure);
        }
    }

    static void ddl(String url, String... statements) {
        tx(url, db -> {
            try (var statement = db.createStatement()) {
                for (String sql : statements) statement.execute(sql);
            }
            return null;
        });
    }
}
