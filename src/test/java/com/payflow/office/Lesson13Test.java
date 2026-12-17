package com.payflow.office;

import com.payflow.bank.Result;
import org.junit.jupiter.api.Test;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson13Test {
    @Test
    void 기초_잔액과_분개로_잔액을_재구성한다() {
        String database = url();
        var bank = new JournalBank(database);
        bank.open("SCHOOL", 300_000);
        bank.open("student", 20_000);
        var p = pay("P1", "student");
        assertEquals(Result.PAID, bank.send(p));
        var again = new JournalBank(database);
        assertEquals(Result.PAID, again.send(p));
        assertEquals(1, again.entries("P1"));
        assertEquals(120_000, again.balance("student"));
        assertEquals(200_000, again.balance("SCHOOL"));
        assertEquals(320_000, again.balance("student") + again.balance("SCHOOL"));
    }
}
