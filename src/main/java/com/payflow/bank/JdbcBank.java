package com.payflow.bank;

import com.payflow.account.Account;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Optional;

public final class JdbcBank implements Bank {
    private final String jdbcUrl;

    // 메모리 DB는 여러 연결에서 공유하도록 jdbc:h2:mem:bank;DB_CLOSE_DELAY=-1 형태로 지정한다.
    public JdbcBank(String jdbcUrl) {
        this.jdbcUrl = jdbcUrl;
        try (var db = connect(); var statement = db.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS bank_accounts (
                        id VARCHAR(128) PRIMARY KEY,
                        balance BIGINT NOT NULL CHECK (balance >= 0)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS bank_payments (
                        id VARCHAR(128) PRIMARY KEY,
                        sender VARCHAR(128) NOT NULL,
                        recipient VARCHAR(128) NOT NULL,
                        amount BIGINT NOT NULL CHECK (amount > 0),
                        outcome VARCHAR(8) CHECK (
                            CASE outcome WHEN 'PAID' THEN TRUE WHEN 'REJECTED' THEN TRUE
                            ELSE outcome IS NULL END)
                    )
                    """);
        } catch (SQLException e) {
            throw new IllegalStateException("은행 테이블 생성 실패", e);
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(jdbcUrl);
    }

    public void open(String id, long balance) {
        Payment.checkId(id);
        var account = new Account(balance);
        String sql = "INSERT INTO bank_accounts (id, balance) VALUES (?, ?)";
        try (var db = connect(); var insert = db.prepareStatement(sql)) {
            insert.setString(1, id);
            insert.setLong(2, account.getBalance());
            insert.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("계좌 개설 실패", e);
        }
    }

    @Override
    public Result send(Payment payment) {
        try (var db = connect()) {
            db.setAutoCommit(false);
            try {
                reserve(db, payment);
                Result result = transfer(db, payment);
                recordResult(db, payment.id(), result);
                db.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                db.rollback();
                // 이 트랜잭션의 유일한 INSERT는 지급 ID 등록이다.
                if (e instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                    return lookup(payment).orElseThrow();
                }
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("은행 이체 처리 실패", e);
        }
    }

    private void reserve(Connection db, Payment payment) throws SQLException {
        String sql = """
                INSERT INTO bank_payments (id, sender, recipient, amount)
                VALUES (?, ?, ?, ?)
                """;
        try (var insert = db.prepareStatement(sql)) {
            insert.setString(1, payment.id());
            insert.setString(2, payment.from());
            insert.setString(3, payment.to());
            insert.setLong(4, payment.amount());
            insert.executeUpdate();
        }
    }

    private Result transfer(Connection db, Payment payment) throws SQLException {
        // 반대 방향의 송금도 같은 순서로 두 행을 잠근다.
        boolean senderFirst = payment.from().compareTo(payment.to()) < 0;
        String first = senderFirst ? payment.from() : payment.to();
        String second = senderFirst ? payment.to() : payment.from();
        Account a = lockAccount(db, first);
        Account b = lockAccount(db, second);
        if (a == null || b == null) {
            return Result.REJECTED;
        }

        Account sender = senderFirst ? a : b;
        Account recipient = senderFirst ? b : a;
        try {
            sender.transferTo(recipient, payment.amount());
        } catch (IllegalStateException | ArithmeticException e) {
            return Result.REJECTED; // 잔액 부족 또는 입금 후 long 범위 초과
        }
        saveBalance(db, payment.from(), sender);
        saveBalance(db, payment.to(), recipient);
        return Result.PAID;
    }

    private Account lockAccount(Connection db, String id) throws SQLException {
        String sql = "SELECT balance FROM bank_accounts WHERE id = ? FOR UPDATE";
        try (var query = db.prepareStatement(sql)) {
            query.setString(1, id);
            try (var rows = query.executeQuery()) {
                return rows.next() ? new Account(rows.getLong(1)) : null;
            }
        }
    }

    private void saveBalance(Connection db, String id, Account account) throws SQLException {
        String sql = "UPDATE bank_accounts SET balance = ? WHERE id = ?";
        try (var update = db.prepareStatement(sql)) {
            update.setLong(1, account.getBalance());
            update.setString(2, id);
            update.executeUpdate();
        }
    }

    private void recordResult(Connection db, String id, Result result) throws SQLException {
        String sql = "UPDATE bank_payments SET outcome = ? WHERE id = ?";
        try (var update = db.prepareStatement(sql)) {
            update.setString(1, result.name());
            update.setString(2, id);
            update.executeUpdate();
        }
    }

    @Override
    public Optional<Result> lookup(Payment payment) {
        String sql = "SELECT sender, recipient, amount, outcome FROM bank_payments WHERE id = ?";
        try (var db = connect(); var query = db.prepareStatement(sql)) {
            query.setString(1, payment.id());
            try (var rows = query.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                var saved = new Payment(payment.id(), rows.getString("sender"),
                        rows.getString("recipient"), rows.getLong("amount"));
                if (!saved.equals(payment)) {
                    throw new IllegalArgumentException("같은 지급 ID에 다른 요청 내용입니다.");
                }
                return Optional.of(Result.valueOf(rows.getString("outcome")));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("은행 결과 조회 실패", e);
        }
    }

    public long balance(String id) {
        return readLong("SELECT balance FROM bank_accounts WHERE id = ?", id);
    }

    // 원장에서 PAID인 행 하나가 한 건의 이체를 나타낸다.
    public long entries(String paymentId) {
        String sql = "SELECT COUNT(*) FROM bank_payments WHERE id = ? AND outcome = 'PAID'";
        return readLong(sql, paymentId);
    }

    private long readLong(String sql, String id) {
        try (var db = connect(); var query = db.prepareStatement(sql)) {
            query.setString(1, id);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) {
                    throw new IllegalArgumentException("계좌를 찾을 수 없습니다.");
                }
                return rows.getLong(1);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("은행 조회 실패", e);
        }
    }
}
