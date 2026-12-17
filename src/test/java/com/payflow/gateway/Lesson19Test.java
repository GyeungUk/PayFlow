package com.payflow.gateway;

import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class Lesson19Test {
    @Test
    void 조회에도_새_추적번호를_남기되_같은_지급으로_연결한다(@TempDir Path dir) {
        String url = "jdbc:h2:file:" + dir.resolve("trace");
        var trace = new BankTrace(url);
        var row = new Payment("S-9", "school", "kim", 100_000);
        trace.begin(row, "send-1", "B-104");
        trace.begin(row, "query-2", "B-104");
        var reopened = new BankTrace(url);
        assertEquals("S-9", reopened.paymentId("send-1"));
        assertEquals("S-9", reopened.paymentId("query-2"));
        assertThrows(IllegalStateException.class,
                () -> reopened.complete("query-2", "B-105", Result.PAID));
        assertTrue(reopened.outcome("S-9").isEmpty());
        reopened.complete("query-2", "B-104", Result.PAID);
        assertEquals(Result.PAID, trace.outcome("S-9").orElseThrow());
        var wrong = new Payment("S-9", "school", "park", 100_000);
        assertThrows(IllegalArgumentException.class,
                () -> trace.begin(wrong, "send-3", "B-104"));
        assertThrows(IllegalArgumentException.class, () -> trace.paymentId("send-3"));
    }
}
