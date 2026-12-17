package com.payflow.gateway;

import com.payflow.bank.Payment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.UUID;

import static com.payflow.gateway.BankReply.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson21Test {
    @Test
    @Timeout(20)
    void 인증_거절과_전송_후_응답_유실을_구분한다() throws Exception {
        try (var server = new FakeEndpoint()) {
            var p = new Payment("DROP", "school", "kim", 100_000);
            var expired = UUID.randomUUID().toString();
            var refused = server.client.send(BankWire.TAB, p, expired);
            assertEquals(AUTH_REFUSED, refused);
            assertEquals(0, server.count());

            var missing = server.client.send(BankWire.TAB, p, server.valid);
            assertEquals(UNKNOWN, missing);
            assertEquals(1, server.count());
            assertFalse(missing.toString().contains(server.valid));
        }
    }
}
