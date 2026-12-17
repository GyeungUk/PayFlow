package com.payflow.office;

import com.payflow.bank.Payment;
import java.sql.*;
import java.time.Instant;
import java.util.List;
import static com.payflow.office.OfficeDb.*;

/** user는 인증 계층이 전달한 주체다. grant는 관리자용 초기 설정이다. */
public final class ApprovalDesk {
    public enum Role { AUTHOR, APPROVER }
    public record Decision(int version, String actor, String action) {}
    private record Header(String school, String sender, String author, int version, String state) {}
    private final OfficeDb db;

    public ApprovalDesk(String url) {
        db = new OfficeDb(url);
        db.schema("""
            CREATE TABLE IF NOT EXISTS grants_office (
                actor VARCHAR(128), school VARCHAR(128), sender VARCHAR(128), duty VARCHAR(16),
                PRIMARY KEY(actor, school, sender, duty))
            """, """
            CREATE TABLE IF NOT EXISTS requests_office (
                batch VARCHAR(128) PRIMARY KEY, school VARCHAR(128), sender VARCHAR(128),
                author VARCHAR(128), revision INT, phase VARCHAR(16), due_ms BIGINT)
            """, """
            CREATE TABLE IF NOT EXISTS snapshots_office (
                batch VARCHAR(128), revision INT, line_no INT, pid VARCHAR(128),
                recipient VARCHAR(128), amount BIGINT,
                PRIMARY KEY(batch, revision, line_no), UNIQUE(batch, revision, pid))
            """, """
            CREATE TABLE IF NOT EXISTS decisions_office (
                seq BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                batch VARCHAR(128), revision INT, actor VARCHAR(128), action_name VARCHAR(16))
            """);
    }

    public void grant(String user, String school, String account, Role role) {
        db.transaction(c -> update(c, "INSERT INTO grants_office VALUES(?,?,?,?)",
                id(user), id(school), id(account), role.name()));
    }

    private void require(Connection c, String user, String school, String account, Role role)
            throws SQLException {
        var grants = query(c, """
                SELECT 1 FROM grants_office
                WHERE actor=? AND school=? AND sender=? AND duty=?
                """, r -> true, id(user), school, account, role.name());
        if (grants.isEmpty()) throw new SecurityException("권한 없음");
    }

    private Header lock(Connection c, String batch) throws SQLException {
        return query(c, """
                SELECT school,sender,author,revision,phase
                FROM requests_office WHERE batch=? FOR UPDATE
                """, r -> new Header(r.getString(1), r.getString(2), r.getString(3),
                        r.getInt(4), r.getString(5)), id(batch)).stream().findFirst().orElse(null);
    }

    private void log(Connection c, String batch, int version, String actor, String action)
            throws SQLException {
        update(c, "INSERT INTO decisions_office(batch,revision,actor,action_name) VALUES(?,?,?,?)",
                batch, version, actor, action);
    }

    public List<Decision> history(String user, String batch) {
        return db.transaction(c -> {
            Header h = lock(c, batch);
            if (h == null) throw new IllegalArgumentException("명단 없음");
            require(c, user, h.school, h.sender, Role.APPROVER);
            return query(c, "SELECT revision, actor, action_name FROM decisions_office WHERE batch=? ORDER BY seq",
                    r -> new Decision(r.getInt(1), r.getString(2), r.getString(3)), batch);
        });
    }

    public int submit(String user, String school, String batch, List<Payment> input) {
        var rows = List.copyOf(input);
        if (rows.isEmpty()) throw new IllegalArgumentException("빈 명단");
        String account = rows.getFirst().from();
        if (rows.stream().anyMatch(p -> !p.from().equals(account)))
            throw new IllegalArgumentException("한 명단에 하나의 출금 계좌만 허용합니다.");
        return db.transaction(c -> {
            require(c, user, id(school), account, Role.AUTHOR);
            Header h = lock(c, batch);
            int version = h == null ? 1 : Math.incrementExact(h.version);
            if (h == null) {
                update(c, "INSERT INTO requests_office VALUES(?,?,?,?,1,'DRAFT',NULL)",
                        batch, school, account, user);
            } else {
                if (!h.school.equals(school) || !h.sender.equals(account) || !h.author.equals(user))
                    throw new SecurityException("기존 등록자와 학교, 계좌가 일치해야 합니다.");
                if (!List.of("DRAFT", "APPROVED").contains(h.state))
                    throw new IllegalStateException("확정된 예약은 수정할 수 없습니다.");
                update(c, "UPDATE requests_office SET revision=?, phase='DRAFT', due_ms=NULL WHERE batch=?",
                        version, batch);
            }
            int line = 0;
            for (Payment p : rows) {
                update(c, "INSERT INTO snapshots_office VALUES(?,?,?,?,?,?)",
                        batch, version, ++line, p.id(), p.to(), p.amount());
            }
            log(c, batch, version, user, "SUBMIT");
            return version;
        });
    }

    public void approve(String user, String batch, int version, Instant due) {
        db.transaction(c -> {
            Header h = lock(c, batch);
            if (h == null || h.version != version || !h.state.equals("DRAFT"))
                throw new IllegalStateException("현재 검토 중인 버전을 확인하세요.");
            require(c, user, h.school, h.sender, Role.APPROVER);
            if (user.equals(h.author)) throw new SecurityException("자기 결재 금지");
            update(c, "UPDATE requests_office SET phase='APPROVED', due_ms=? WHERE batch=?",
                    due.toEpochMilli(), batch);
            log(c, batch, version, user, "APPROVE");
            return null;
        });
    }

    public boolean cancel(String user, String batch, int version) {
        return db.transaction(c -> {
            Header h = lock(c, batch);
            if (h == null) return false;
            require(c, user, h.school, h.sender, Role.APPROVER);
            int changed = update(c, """
                    UPDATE requests_office SET phase='CANCELLED'
                    WHERE batch=? AND revision=? AND phase='APPROVED'
                    """, batch, version);
            if (changed == 1) log(c, batch, version, user, "CANCEL");
            return changed == 1;
        });
    }

    /** 내부 실행기 전용. 이미 인계한 명단은 다시 반환하지 않는다. */
    public List<Payment> claim(String batch, int version, Instant now) {
        return db.transaction(c -> {
            Header h = lock(c, batch);
            int changed = update(c, """
                    UPDATE requests_office SET phase='CLAIMED'
                    WHERE batch=? AND revision=? AND phase='APPROVED' AND due_ms<=?
                    """, batch, version, now.toEpochMilli());
            if (changed == 0) return List.of();
            log(c, batch, version, "worker", "CLAIM");
            return query(c, """
                    SELECT pid,recipient,amount FROM snapshots_office
                    WHERE batch=? AND revision=? ORDER BY line_no
                    """, r -> new Payment(r.getString(1), h.sender, r.getString(2), r.getLong(3)),
                    batch, version);
        });
    }
}
