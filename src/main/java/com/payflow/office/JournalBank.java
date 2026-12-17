package com.payflow.office;

import com.payflow.bank.*;
import java.sql.*;
import java.util.*;
import static com.payflow.office.OfficeDb.*;

/** 예금은 모의 은행의 부채다. 대변은 잔액 증가, 차변은 감소를 뜻한다. */
public final class JournalBank implements Bank {
    private final OfficeDb db;
    private static final String CASH = "@cash";
    private record Order(Payment payment, String state) {}

    public JournalBank(String url) {
        db = new OfficeDb(url);
        db.schema("""
            CREATE TABLE IF NOT EXISTS journal_accounts (account VARCHAR(128) PRIMARY KEY)
            """, """
            CREATE TABLE IF NOT EXISTS journal_orders (
                pid VARCHAR(128) PRIMARY KEY, sender VARCHAR(128), recipient VARCHAR(128),
                amount BIGINT NOT NULL CHECK(amount>0), phase VARCHAR(16) NOT NULL)
            """, """
            CREATE TABLE IF NOT EXISTS journal_lines (
                pid VARCHAR(140), side VARCHAR(6) CHECK(CASE side WHEN 'DEBIT' THEN TRUE WHEN 'CREDIT' THEN TRUE ELSE FALSE END),
                account VARCHAR(128) NOT NULL, amount BIGINT NOT NULL CHECK(amount>0),
                PRIMARY KEY(pid,side))
            """, """
            CREATE INDEX IF NOT EXISTS journal_by_acct ON journal_lines(account)
            """, """
            CREATE TABLE IF NOT EXISTS journal_reversals (
                original_id VARCHAR(128) PRIMARY KEY REFERENCES journal_orders(pid),
                correction_id VARCHAR(128) UNIQUE NOT NULL REFERENCES journal_orders(pid))
            """);
    }

    public void open(String account, long amount) {
        if (id(account).equals(CASH) || amount < 0) throw new IllegalArgumentException();
        db.transaction(c -> {
            update(c, "INSERT INTO journal_accounts VALUES(?)", account);
            if (amount > 0) post(c, "@open/" + account, CASH, account, amount);
            return null;
        });
    }

    private void post(Connection c, String key, String from, String to, long amount) throws SQLException {
        String sql = "INSERT INTO journal_lines(pid,side,account,amount) VALUES(?,?,?,?)";
        update(c, sql, key, "DEBIT", from, amount);
        update(c, sql, key, "CREDIT", to, amount);
    }

    private long balance(Connection c, String account) throws SQLException {
        return query(c, """
                SELECT COALESCE(SUM(CASE WHEN side='CREDIT' THEN amount ELSE -amount END),0)
                FROM journal_lines WHERE account=?
                """, r -> r.getLong(1), account).getFirst();
    }

    public long balance(String account) {
        return db.transaction(c -> {
            lock(c, account);
            return balance(c, account);
        });
    }

    public long entries(String pid) {
        return db.transaction(c -> query(c, """
                SELECT COUNT(*) FROM journal_lines WHERE pid=? AND side='CREDIT'
                """, r -> r.getLong(1), pid).getFirst());
    }

    private void lock(Connection c, String account) throws SQLException {
        var found = query(c, "SELECT account FROM journal_accounts WHERE account=? FOR UPDATE",
                r -> r.getString(1), account);
        if (found.isEmpty()) throw new IllegalArgumentException("계좌 없음");
    }

    private long available(Connection c, String account) throws SQLException {
        long held = query(c, """
                SELECT COALESCE(SUM(amount),0) FROM journal_orders
                WHERE sender=? AND phase='HELD'
                """, r -> r.getLong(1), account).getFirst();
        return balance(c, account) - held;
    }

    public long available(String account) {
        return db.transaction(c -> {
            lock(c, account);
            return available(c, account);
        });
    }

    private Optional<Order> find(Connection c, String key) throws SQLException {
        return query(c, """
                SELECT sender,recipient,amount,phase FROM journal_orders WHERE pid=?
                """, r -> new Order(new Payment(key, r.getString(1), r.getString(2), r.getLong(3)),
                r.getString(4)), key).stream().findFirst();
    }

    private static String check(Order order, Payment p) {
        if (!order.payment.equals(p)) throw new IllegalArgumentException("같은 번호에 다른 거래");
        return order.state;
    }

    private String submit(Connection c, Payment p, boolean reserve) throws SQLException {
        if (p.id().startsWith("@open/")) throw new IllegalArgumentException("기초 잔액 전용 번호");
        var accounts = query(c, """
                SELECT account FROM journal_accounts
                WHERE account IN (?,?) ORDER BY account FOR UPDATE
                """, r -> r.getString(1), p.from(), p.to());
        var prior = find(c, p.id());
        if (prior.isPresent()) return check(prior.get(), p);
        boolean enough = accounts.size() == 2 && available(c, p.from()) >= p.amount();
        if (enough && !reserve) Math.addExact(balance(c, p.to()), p.amount());
        String state = !enough ? "REJECTED" : reserve ? "HELD" : "PAID";
        update(c, "INSERT INTO journal_orders VALUES(?,?,?,?,?)",
                p.id(), p.from(), p.to(), p.amount(), state);
        if (state.equals("PAID")) post(c, p.id(), p.from(), p.to(), p.amount());
        return state;
    }

    @Override
    public Result send(Payment p) {
        String state;
        try {
            state = db.transaction(c -> submit(c, p, false));
        } catch (Duplicate collision) {
            state = db.transaction(c -> check(find(c, p.id()).orElseThrow(), p));
        }
        return outcome(state).orElseThrow(() -> new IllegalStateException("보류 건은 별도로 확정하세요."));
    }

    private Optional<Result> outcome(String state) {
        return switch (state) {
            case "PAID" -> Optional.of(Result.PAID);
            case "RELEASED", "REJECTED" -> Optional.of(Result.REJECTED);
            default -> Optional.empty();
        };
    }

    @Override
    public Optional<Result> lookup(Payment p) {
        return db.transaction(c -> find(c, p.id()).flatMap(order -> outcome(check(order, p))));
    }

    public boolean hold(Payment p) {
        return db.transaction(c -> submit(c, p, true).equals("HELD"));
    }

    public void holdAll(List<Payment> input) {
        var rows = List.copyOf(input);
        if (rows.isEmpty() || rows.stream().map(Payment::id).distinct().count() != rows.size()
                || rows.stream().map(Payment::from).distinct().count() != 1)
            throw new IllegalArgumentException("명단과 출금 계좌를 확인하세요.");
        db.transaction(c -> {
            var accounts = new TreeSet<String>();
            accounts.add(rows.getFirst().from());
            rows.forEach(p -> accounts.add(p.to()));
            for (String account : accounts) lock(c, account);
            for (var p : rows) {
                if (!submit(c, p, true).equals("HELD"))
                    throw new IllegalStateException("전액 보류 실패");
            }
            return null;
        });
    }

    public boolean capture(String pid) { return settle(pid, true); }
    public boolean release(String pid) { return settle(pid, false); }

    private boolean settle(String pid, boolean capture) {
        return db.transaction(c -> {
            var p = find(c, pid).orElseThrow().payment;
            for (String account : new TreeSet<>(List.of(p.from(), p.to()))) lock(c, account);
            int changed = update(c, """
                    UPDATE journal_orders SET phase=? WHERE pid=? AND phase='HELD'
                    """, capture ? "PAID" : "RELEASED", pid);
            if (changed == 0) return false;
            if (capture) {
                Math.addExact(balance(c, p.to()), p.amount());
                post(c, pid, p.from(), p.to(), p.amount());
            }
            return true;
        });
    }

    /** 모의 은행 안의 정정만 다룬다. 원거래는 유지한다. */
    public void reverse(String original, String correction) {
        db.transaction(c -> {
            Order order = find(c, original).orElseThrow();
            if (!order.state.equals("PAID")) throw new IllegalStateException("완료 건만 정정 가능");
            var p = order.payment;
            var opposite = new Payment(correction, p.to(), p.from(), p.amount());
            for (String account : new TreeSet<>(List.of(p.from(), p.to()))) lock(c, account);
            if (find(c, correction).isPresent()) throw new IllegalArgumentException("정정 번호 중복");
            if (!submit(c, opposite, false).equals("PAID"))
                throw new IllegalStateException("정정 잔액 부족");
            update(c, "INSERT INTO journal_reversals VALUES(?,?)", original, correction);
            return null;
        });
    }
}
