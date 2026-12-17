package com.payflow.office;

import com.payflow.bank.Payment;
import java.util.List;
import static com.payflow.office.OfficeDb.*;

/** 지급 차수와 학생을 포함한 지급 근거 하나마다 송금 ID 하나를 발급한다. */
public final class AwardRegistry {
    public record Cycle(String school, String term, String program, int installment) {
        public Cycle {
            id(school); id(term); id(program);
            if (installment < 1) throw new IllegalArgumentException("차수는 1부터 시작합니다.");
        }
    }

    public record Award(String student, Payment payment) {
        public Award { id(student); java.util.Objects.requireNonNull(payment); }
    }

    private final OfficeDb db;

    public AwardRegistry(String url) {
        db = new OfficeDb(url);
        db.schema("""
            CREATE TABLE IF NOT EXISTS awards (
                school VARCHAR(128), term VARCHAR(128), program VARCHAR(128),
                installment INT, student VARCHAR(128),
                payment_id VARCHAR(128) NOT NULL UNIQUE,
                sender VARCHAR(128) NOT NULL, recipient VARCHAR(128) NOT NULL,
                amount BIGINT NOT NULL CHECK (amount > 0),
                PRIMARY KEY (school, term, program, installment, student))
            """);
    }

    public List<Payment> register(Cycle cycle, List<Award> awards) {
        var rows = List.copyOf(awards);
        if (rows.isEmpty()) throw new IllegalArgumentException("빈 명단입니다.");
        return db.transaction(c -> {
            for (var row : rows) {
                var p = row.payment();
                update(c, "INSERT INTO awards VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        cycle.school(), cycle.term(), cycle.program(), cycle.installment(),
                        row.student(), p.id(), p.from(), p.to(), p.amount());
            }
            return rows.stream().map(Award::payment).toList();
        });
    }
}
