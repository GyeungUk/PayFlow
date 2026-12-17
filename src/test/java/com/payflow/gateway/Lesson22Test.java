package com.payflow.gateway;

import com.payflow.bank.Payment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static com.payflow.gateway.BankReply.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson22Test {
    @Test
    @Timeout(20)
    void 통신이_성공해도_업무_응답을_따로_확인한다() throws Exception {
        try (var server = new FakeEndpoint()) {
            assertEquals(DECLINED, send(server, "NO"));
            assertEquals(PENDING, send(server, "WAIT"));
            assertEquals(UNKNOWN, send(server, "ODD"));
            assertEquals(3, server.count());
        }
        assertEquals(PAID, decode(200, "00:P1", "P1"));
        assertEquals(UNKNOWN, decode(200, "00:P2", "P1"));
        assertEquals(UNKNOWN, decode(200, "99:P1", "P1"));
        assertEquals(UNKNOWN, decode(503, "00:P1", "P1"));
    }

    private BankReply send(FakeEndpoint server, String id) {
        var p = new Payment(id, "school", "kim", 100_000);
        return server.client.send(BankWire.TAB, p, server.valid);
    }
}
