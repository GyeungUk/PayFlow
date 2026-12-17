package com.payflow.recovery;

import com.payflow.bank.Payment;
import com.payflow.recovery.BatchReport.Item;
import com.payflow.recovery.BatchReport.State;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/** 불변 명단만 저장한다. 변경되는 지급 결과의 원본은 payouts 한 곳이다. */
final class ManifestStore {
    private final String url;

    ManifestStore(String url) {
        this.url = url;
        try (var db = connect(); var ddl = db.createStatement()) {
            ddl.execute("""
                    CREATE TABLE IF NOT EXISTS payout_batches (
                        batch_id VARCHAR(128) PRIMARY KEY,
                        item_count INTEGER NOT NULL CHECK (item_count > 0)
                    )
                    """);
            ddl.execute("""
                    CREATE TABLE IF NOT EXISTS payout_items (
                        batch_id VARCHAR(128) NOT NULL REFERENCES payout_batches(batch_id),
                        seq_no INTEGER NOT NULL CHECK (seq_no > 0),
                        payment_id VARCHAR(128) NOT NULL UNIQUE,
                        sender VARCHAR(128) NOT NULL,
                        recipient VARCHAR(128) NOT NULL,
                        amount BIGINT NOT NULL CHECK (amount > 0),
                        PRIMARY KEY (batch_id, seq_no)
                    )
                    """);
        } catch (SQLException e) {
            throw new IllegalStateException("지급 명단 테이블 생성 실패", e);
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url);
    }

    void register(String id, List<Payment> rows) {
        try (var db = connect()) {
            db.setAutoCommit(false);
            try {
                insert(db, id, rows);
                if (read(db, id).ready() != rows.size()) {
                    throw new IllegalArgumentException("이미 제출한 지급 ID입니다.");
                }
                db.commit();
            } catch (SQLException | RuntimeException failure) {
                db.rollback();
                if (failure instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                    // 같은 명단의 재등록은 성공으로 본다. 다른 묶음과의 ID 충돌은 거절한다.
                    var existing = read(db, id);
                    var saved = existing.items().stream().map(Item::payment).toList();
                    if (saved.equals(rows)) {
                        return;
                    }
                    throw new IllegalArgumentException("등록한 명단과 순서 또는 내용이 다릅니다.", failure);
                }
                throw failure;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("지급 명단 저장 실패", e);
        }
    }

    private void insert(Connection db, String id, List<Payment> rows) throws SQLException {
        String header = "INSERT INTO payout_batches (batch_id, item_count) VALUES (?, ?)";
        String detail = """
                INSERT INTO payout_items
                    (batch_id, seq_no, payment_id, sender, recipient, amount)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (var batch = db.prepareStatement(header); var line = db.prepareStatement(detail)) {
            batch.setString(1, id);
            batch.setInt(2, rows.size());
            batch.executeUpdate();

            // 겹치는 명단의 등록 순서를 통일하고 실제 제출 순서는 seq_no에 보존한다.
            var indices = IntStream.range(0, rows.size()).boxed()
                    .sorted(Comparator.comparing(i -> rows.get(i).id())).toList();
            for (int index : indices) {
                Payment p = rows.get(index);
                line.setString(1, id);
                line.setInt(2, index + 1);
                line.setString(3, p.id());
                line.setString(4, p.from());
                line.setString(5, p.to());
                line.setLong(6, p.amount());
                line.addBatch();
            }
            line.executeBatch();
        }
    }

    BatchReport read(String id) {
        try (var db = connect()) {
            return read(db, id);
        } catch (SQLException e) {
            throw new IllegalStateException("지급 명단 조회 실패", e);
        }
    }

    private BatchReport read(Connection db, String id) throws SQLException {
        String sql = """
                SELECT b.item_count, i.payment_id, i.sender, i.recipient, i.amount,
                       p.status, p.sender AS saved_sender, p.recipient AS saved_recipient,
                       p.amount AS saved_amount
                FROM payout_batches b
                JOIN payout_items i ON i.batch_id = b.batch_id
                LEFT JOIN payouts p ON p.id = i.payment_id
                WHERE b.batch_id = ?
                ORDER BY i.seq_no
                """;
        try (var query = db.prepareStatement(sql)) {
            query.setString(1, id);
            try (var rs = query.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalArgumentException("등록된 명단이 없거나 지급 ID가 다른 명단에 속합니다.");
                }
                int expected = rs.getInt("item_count");
                var items = new ArrayList<Item>();
                do {
                    var payment = new Payment(rs.getString("payment_id"), rs.getString("sender"),
                            rs.getString("recipient"), rs.getLong("amount"));
                    String status = rs.getString("status");
                    if (status != null && !payment.equals(new Payment(payment.id(),
                            rs.getString("saved_sender"), rs.getString("saved_recipient"), rs.getLong("saved_amount")))) {
                        throw new IllegalStateException("명단과 제출 내용이 다른 지급 ID " + payment.id());
                    }
                    State state = status == null ? State.READY : State.valueOf(status);
                    items.add(new Item(payment, state));
                } while (rs.next());
                if (items.size() != expected) {
                    throw new IllegalStateException("명단의 건수가 일치하지 않습니다.");
                }
                return new BatchReport(id, items);
            }
        }
    }

    List<String> unfinished() {
        String sql = """
                SELECT DISTINCT i.batch_id
                FROM payout_items i LEFT JOIN payouts p ON p.id = i.payment_id
                WHERE p.id IS NULL OR p.status = 'CHECKING'
                   OR p.sender <> i.sender OR p.recipient <> i.recipient OR p.amount <> i.amount
                ORDER BY i.batch_id
                """;
        try (var db = connect(); var query = db.prepareStatement(sql);
             var rs = query.executeQuery()) {
            var ids = new ArrayList<String>();
            while (rs.next()) ids.add(rs.getString(1));
            return List.copyOf(ids);
        } catch (SQLException e) {
            throw new IllegalStateException("미완료 명단 조회 실패", e);
        }
    }
}
