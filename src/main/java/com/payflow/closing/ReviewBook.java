package com.payflow.closing;

import com.payflow.recovery.BatchReport;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import static com.payflow.closing.Reconciliation.Kind.STATUS;
import static com.payflow.recovery.BatchReport.State.*;

/** 이미 검증된 파일 한 건을 대상으로 조사 근거와 후속 조치를 원자적으로 보관한다. */
public final class ReviewBook {
    public enum Action { CONFIRM, INVESTIGATE }
    public record Ticket(String paymentId, Reconciliation.Kind reason, Action action,
                         long localWon, long bankWon, String localState, String bankState) {}
    private final String url;

    public ReviewBook(String url) throws SQLException {
        this.url = url;
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
            sql.execute("""
                    CREATE TABLE IF NOT EXISTS review_tickets (
                        source_id VARCHAR(80), payment_id VARCHAR(128), reason VARCHAR(20),
                        action_taken VARCHAR(20), local_won BIGINT, bank_won BIGINT,
                        local_state VARCHAR(12), bank_state VARCHAR(12),
                        PRIMARY KEY (source_id, payment_id)
                    )
                    """);
        }
    }

    private static Ticket classify(Reconciliation.Difference difference) {
        var own = difference.local();
        var bank = difference.bank();
        boolean confirm = difference.kind() == STATUS && own.state() == CHECKING
                && (bank.state() == PAID || bank.state() == REJECTED);
        return new Ticket(difference.paymentId(), difference.kind(),
                confirm ? Action.CONFIRM : Action.INVESTIGATE,
                own == null ? 0 : own.payment().amount(),
                bank == null ? 0 : bank.payment().amount(),
                own == null ? "MISSING" : own.state().name(),
                bank == null ? "MISSING" : bank.state().name());
    }

    public List<Ticket> review(BatchReport local, String sourceId) throws SQLException {
        var bank = new BankFileInbox(url).read(sourceId);
        var tickets = Reconciliation.compare(local, bank).stream()
                .map(ReviewBook::classify).toList();
        String sql = "INSERT INTO review_tickets VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (var db = DriverManager.getConnection(url); var insert = db.prepareStatement(sql)) {
            db.setAutoCommit(false);
            try {
                for (Ticket t : tickets) {
                    insert.setString(1, sourceId);
                    insert.setString(2, t.paymentId());
                    insert.setString(3, t.reason().name());
                    insert.setString(4, t.action().name());
                    insert.setLong(5, t.localWon());
                    insert.setLong(6, t.bankWon());
                    insert.setString(7, t.localState());
                    insert.setString(8, t.bankState());
                    insert.addBatch();
                }
                insert.executeBatch();
                db.commit();
            } catch (SQLException e) {
                db.rollback();
                throw e;
            }
        }
        return tickets;
    }
}
