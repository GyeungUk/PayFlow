package com.payflow.office;

import java.time.LocalDate;
import static com.payflow.office.OfficeDb.*;

/** 날짜는 지급 업무가 확정한 영업일이다. 금액 단위는 원이다. */
public final class DayLimit {
    private final OfficeDb db;

    public DayLimit(String url) {
        db = new OfficeDb(url);
        db.schema("""
            CREATE TABLE IF NOT EXISTS daily_caps (
                account VARCHAR(128), business_day DATE, ceiling BIGINT NOT NULL CHECK(ceiling>0),
                used BIGINT NOT NULL CHECK(used>=0 AND used<=ceiling),
                PRIMARY KEY(account,business_day))
            """, """
            CREATE TABLE IF NOT EXISTS daily_bookings (
                batch VARCHAR(128) PRIMARY KEY, account VARCHAR(128), business_day DATE,
                amount BIGINT NOT NULL CHECK(amount>0), phase VARCHAR(16) NOT NULL,
                FOREIGN KEY(account,business_day) REFERENCES daily_caps(account,business_day))
            """);
    }

    public void set(String account, LocalDate day, long ceiling) {
        if (ceiling <= 0) throw new IllegalArgumentException("한도는 양수여야 합니다.");
        db.transaction(c -> update(c, "INSERT INTO daily_caps VALUES(?,?,?,0)", id(account), day, ceiling));
    }

    public boolean reserve(String batch, String account, LocalDate day, long amount) {
        if (amount <= 0) throw new IllegalArgumentException("금액은 양수여야 합니다.");
        return db.transaction(c -> {
            int rows = update(c, """
                UPDATE daily_caps SET used=used+?
                WHERE account=? AND business_day=? AND ceiling-used>=?
                """, amount, id(account), day, amount);
            if (rows == 0) return false;
            update(c, "INSERT INTO daily_bookings VALUES(?,?,?,?,'HELD')",
                    id(batch), account, day, amount);
            return true;
        });
    }

    public boolean finish(String batch, boolean paid) {
        return db.transaction(c -> {
            int rows = update(c, """
                UPDATE daily_bookings SET phase=? WHERE batch=? AND phase='HELD'
                """, paid ? "SPENT" : "RETURNED", id(batch));
            if (rows == 0) return false;
            if (!paid) {
                update(c, """
                    UPDATE daily_caps SET used=used-(SELECT amount FROM daily_bookings WHERE batch=?)
                    WHERE (account,business_day) IN
                    (SELECT account,business_day FROM daily_bookings WHERE batch=?)
                    """, batch, batch);
            }
            return true;
        });
    }

    public long remaining(String account, LocalDate day) {
        return db.transaction(c -> query(c, """
                SELECT ceiling-used FROM daily_caps WHERE account=? AND business_day=?
                """, r -> r.getLong(1), account, day).getFirst());
    }
}
