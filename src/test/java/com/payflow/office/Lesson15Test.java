package com.payflow.office;

import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import org.junit.jupiter.api.Test;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson15Test {
    @Test
    void 보류와_해제와_확정을_구분한다() {
        var bank = new JournalBank(url());
        bank.open("SCHOOL", 100_000_000);
        bank.open("student", 0);
        var p = pay("P1", "student");
        assertTrue(bank.hold(p));
        assertTrue(bank.hold(p));
        assertEquals(100_000_000, bank.balance("SCHOOL"));
        assertEquals(99_900_000, bank.available("SCHOOL"));
        var large = new Payment("P2", "SCHOOL", "student", 100_000_000);
        assertEquals(Result.REJECTED, bank.send(large));
        assertTrue(bank.release("P1"));
        assertFalse(bank.release("P1"));
        assertFalse(bank.capture("P1"));
        assertEquals(100_000_000, bank.available("SCHOOL"));

        assertTrue(bank.hold(pay("P3", "student")));
        assertTrue(bank.capture("P3"));
        assertFalse(bank.capture("P3"));
        assertFalse(bank.release("P3"));
        assertEquals(99_900_000, bank.available("SCHOOL"));
        assertEquals(100_000, bank.balance("student"));
    }
}
