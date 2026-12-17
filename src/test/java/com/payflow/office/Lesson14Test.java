package com.payflow.office;

import org.junit.jupiter.api.Test;
import java.sql.DriverManager;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson14Test {
    @Test
    void 대변_기록이_실패하면_차변과_지급_주문도_사라진다() throws Exception {
        String database = url();
        var bank = new JournalBank(database);
        bank.open("SCHOOL", 300_000);
        bank.open("student", 20_000);
        var payment = pay("P1", "student");
        try (var db = DriverManager.getConnection(database); var sql = db.createStatement()) {
            sql.execute("""
                    ALTER TABLE journal_lines ADD CONSTRAINT break_credit
                    CHECK (pid <> 'P1' OR side <> 'CREDIT')
                    """);
            assertThrows(IllegalStateException.class, () -> bank.send(payment));
            assertTrue(bank.lookup(payment).isEmpty());
            assertEquals(300_000, bank.balance("SCHOOL"));
            assertEquals(20_000, bank.balance("student"));
            sql.execute("ALTER TABLE journal_lines DROP CONSTRAINT break_credit");
            bank.send(payment);
            try (var invalid = sql.executeQuery("""
                    SELECT pid FROM journal_lines GROUP BY pid
                    HAVING COUNT(*) <> 2 OR MIN(amount) <> MAX(amount)
                    """)) {
                assertFalse(invalid.next());
            }
            assertEquals(1, bank.entries("P1"));
        }
    }
}
