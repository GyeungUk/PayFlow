package com.payflow.account;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExceptionFlowTest {

    @Test
    void 출금_후_예외만_던지면_출금한_돈은_자동으로_복구되지_않는다() {
        Account a = new Account(10_000);
        Account b = new Account(2_000);

        assertThrows(IllegalStateException.class, () -> {
            a.withdraw(3_000);
            throw new IllegalStateException("입금 거절"); // B의 입금 실패를 가정한다.
        });

        assertEquals(7_000, a.getBalance());
        assertEquals(2_000, b.getBalance());
    }
}
