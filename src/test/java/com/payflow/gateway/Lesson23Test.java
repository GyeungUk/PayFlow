package com.payflow.gateway;

import com.payflow.bank.Payment;
import org.junit.jupiter.api.Test;

import static com.payflow.gateway.TransferHold.State.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson23Test {
    @Test
    void 사전_조회_뒤_입금이_정지되면_거절_사유와_보류_해제를_남긴다() {
        var p = new Payment("P3", "school", "kim", 100_000);
        var account = new Recipient();
        assertTrue(account.canReceive());
        var hold = new TransferHold(p, 300_000);
        assertEquals(200_000, hold.inspect().available());

        account.suspended = true;
        var answer = account.deposit();
        var result = hold.respond("P3", answer, "SUSPENDED");
        assertEquals(RELEASED, result.state());
        assertEquals("SUSPENDED", result.reason());
        assertEquals(300_000, result.available());
        assertEquals(result, hold.respond("P3", answer, "SUSPENDED"));
    }

    @Test
    void 미확정이면_보류를_유지하고_입금이_확인되면_지출한다() {
        var p = new Payment("P4", "school", "lee", 100_000);
        var hold = new TransferHold(p, 300_000);
        assertEquals(HELD, hold.respond("P4", BankReply.UNKNOWN, "").state());
        assertEquals(POSTED, hold.respond("P4", BankReply.PAID, "").state());
        assertEquals(200_000, hold.inspect().available());
    }

    private static class Recipient {
        boolean suspended;

        boolean canReceive() {
            return !suspended;
        }

        BankReply deposit() {
            return canReceive() ? BankReply.PAID : BankReply.DECLINED;
        }
    }
}
