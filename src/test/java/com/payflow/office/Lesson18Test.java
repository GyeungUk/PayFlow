package com.payflow.office;

import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import org.junit.jupiter.api.Test;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson18Test {
    @Test
    void 정정은_별도_거래로_한번만_기록한다() {
        var bank = new JournalBank(url());
        bank.open("SCHOOL", 300_000);
        bank.open("student", 120_000);
        var original = pay("P1", "student");
        assertEquals(Result.PAID, bank.send(original));
        assertEquals(220_000, bank.balance("student"));
        bank.reverse("P1", "R1");

        assertEquals(Result.PAID, bank.lookup(original).orElseThrow());
        assertEquals(1, bank.entries("P1"));
        assertEquals(1, bank.entries("R1"));
        assertEquals(300_000, bank.balance("SCHOOL"));
        assertEquals(120_000, bank.balance("student"));
        assertThrows(IllegalArgumentException.class, () -> bank.reverse("P1", "R2"));
        assertEquals(0, bank.entries("R2"));
        assertEquals(120_000, bank.balance("student"));
    }

    @Test
    void 정정_자금이_부족하면_원거래만_남는다() {
        var bank = new JournalBank(url());
        bank.open("SCHOOL", 100_000);
        bank.open("student", 0);
        bank.open("other", 0);
        bank.send(pay("P1", "student"));
        bank.send(new Payment("P2", "student", "other", 100_000));
        assertThrows(IllegalStateException.class, () -> bank.reverse("P1", "R1"));
        assertEquals(0, bank.entries("R1"));
        assertEquals(0, bank.balance("student"));
        assertEquals(100_000, bank.balance("other"));
    }
}
