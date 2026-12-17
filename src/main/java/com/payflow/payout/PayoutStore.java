package com.payflow.payout;

import com.payflow.bank.Payment;
import com.payflow.bank.Result;

import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

final class PayoutStore {
    record Row(Payment payment, Status status) {}

    private final String jdbcUrl;

    PayoutStore(String jdbcUrl) {
        this.jdbcUrl = jdbcUrl;
        String sql = """
                CREATE TABLE IF NOT EXISTS payouts (
                    id VARCHAR(128) PRIMARY KEY,
                    sender VARCHAR(128) NOT NULL,
                    recipient VARCHAR(128) NOT NULL,
                    amount BIGINT NOT NULL CHECK (amount > 0),
                    status VARCHAR(8) NOT NULL CHECK (
                        CASE status WHEN 'CHECKING' THEN TRUE WHEN 'PAID' THEN TRUE
                        WHEN 'REJECTED' THEN TRUE ELSE FALSE END)
                )
                """;
        try (var db = DriverManager.getConnection(jdbcUrl);
             var statement = db.createStatement()) {
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("지급 테이블 생성 실패", e);
        }
    }

    // 기본 자동 커밋을 사용한다. INSERT가 끝나면 다른 연결에서도 요청을 볼 수 있다.
    boolean insert(Payment payment) {
        String sql = """
                INSERT INTO payouts (id, sender, recipient, amount, status)
                VALUES (?, ?, ?, ?, 'CHECKING')
                """;
        try (var db = DriverManager.getConnection(jdbcUrl);
             var statement = db.prepareStatement(sql)) {
            statement.setString(1, payment.id());
            statement.setString(2, payment.from());
            statement.setString(3, payment.to());
            statement.setLong(4, payment.amount());
            statement.executeUpdate();
            return true;
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) { // H2 기본 키 중복
                return false;
            }
            throw new IllegalStateException("지급 요청 저장 실패", e);
        }
    }

    Row find(String id) {
        String sql = "SELECT * FROM payouts WHERE id = ?";
        try (var db = DriverManager.getConnection(jdbcUrl);
             var statement = db.prepareStatement(sql)) {
            statement.setString(1, id);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) {
                    throw new IllegalArgumentException("등록되지 않은 지급 ID입니다.");
                }
                return new Row(payment(rows), Status.valueOf(rows.getString("status")));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("지급 건 조회 실패", e);
        }
    }

    List<Payment> pending() {
        String sql = "SELECT * FROM payouts WHERE status = 'CHECKING' ORDER BY id";
        try (var db = DriverManager.getConnection(jdbcUrl);
             var statement = db.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            List<Payment> payments = new ArrayList<>();
            while (rows.next()) {
                payments.add(payment(rows));
            }
            return List.copyOf(payments);
        } catch (SQLException e) {
            throw new IllegalStateException("미확정 지급 목록 조회 실패", e);
        }
    }

    private Payment payment(ResultSet row) throws SQLException {
        return new Payment(row.getString("id"), row.getString("sender"),
                row.getString("recipient"), row.getLong("amount"));
    }

    Status finish(String id, Result result) {
        Status status = switch (result) {
            case PAID -> Status.PAID;
            case REJECTED -> Status.REJECTED;
        };
        String sql = """
                UPDATE payouts SET status = ?
                WHERE id = ? AND status = 'CHECKING'
                """;
        try (var db = DriverManager.getConnection(jdbcUrl);
             var statement = db.prepareStatement(sql)) {
            statement.setString(1, status.name());
            statement.setString(2, id);
            if (statement.executeUpdate() == 1) {
                return status;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("지급 결과 저장 실패", e);
        }
        return find(id).status();
    }
}
