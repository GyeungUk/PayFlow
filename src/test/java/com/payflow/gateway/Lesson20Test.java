package com.payflow.gateway;

import com.payflow.bank.Payment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static com.payflow.gateway.BankWire.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson20Test {
    @Test
    @Timeout(20)
    void 두_규격을_독립_프로세스의_기대값과_대조한다() throws Exception {
        try (var server = new FakeEndpoint()) {
            var a = new Payment("P1", "school", "A&B", 100_000);
            var b = new Payment("P2", "school", "A&B", 100_000);
            assertEquals(BankReply.PAID, server.client.send(FORM, a, server.valid));
            assertEquals(BankReply.PAID, server.client.send(TAB, b, server.valid));
            assertEquals(BankReply.UNKNOWN, server.client.send(TAB, a, server.valid));
            assertEquals(2, server.count());
        }
    }

    @Test
    void 탭_구분자와_데이터가_섞이지_않는다() {
        var row = new Payment("P2", "school", "A\tB", 100_000);
        assertThrows(IllegalArgumentException.class, () -> TAB.encode(row));
    }
}
