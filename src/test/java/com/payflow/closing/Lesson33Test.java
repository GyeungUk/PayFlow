package com.payflow.closing;

import com.payflow.bank.Payment;
import com.payflow.recovery.BatchReport;
import com.payflow.recovery.BatchReport.Item;
import org.junit.jupiter.api.Test;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import static com.payflow.closing.ReviewBook.Action.*;
import static com.payflow.recovery.BatchReport.State.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson33Test {
    @Test
    void 상태와_금액을_나누고_조사_근거를_저장한다() throws Exception {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        var local = new BatchReport("B", List.of(
                new Item(new Payment("P1", "S", "A", 100), CHECKING),
                new Item(new Payment("P2", "S", "B", 100), CHECKING),
                new Item(new Payment("P3", "S", "C", 100), REJECTED)));
        new BankFileInbox(url).receive("""
                F1,3,301
                P1,S,A,100,PAID
                P2,S,B,101,PAID
                P3,S,C,100,PAID
                """);
        var tickets = new ReviewBook(url).review(local, "F1");
        assertEquals(CONFIRM, tickets.get(0).action());
        assertEquals(INVESTIGATE, tickets.get(1).action());
        assertEquals(INVESTIGATE, tickets.get(2).action());
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement();
             var rs = sql.executeQuery("SELECT * FROM review_tickets WHERE payment_id='P2'")) {
            assertTrue(rs.next());
            assertEquals("AMOUNT", rs.getString("reason"));
            assertEquals(100, rs.getLong("local_won"));
            assertEquals(101, rs.getLong("bank_won"));
        }
        assertEquals(2, local.checking());
    }
}
