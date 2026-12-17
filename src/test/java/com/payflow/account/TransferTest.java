package com.payflow.account;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TransferTest {
    private final Account a = new Account(10_000);
    private final Account b = new Account(2_000);

    @Test
    void 이체하면_두_잔액의_합이_보존된다() {
        a.transferTo(b, 3_000);

        assertEquals(7_000, a.getBalance());
        assertEquals(5_000, b.getBalance());
        assertEquals(12_000, a.getBalance() + b.getBalance());
    }

    @Test
    void 입금할_수_없으면_출금하지_않는다() {
        Account full = new Account(Long.MAX_VALUE);
        assertThrows(ArithmeticException.class, () -> a.transferTo(full, 1));

        assertEquals(10_000, a.getBalance());
        assertEquals(Long.MAX_VALUE, full.getBalance());
    }

    @Test
    void 출금할_수_없으면_입금하지_않는다() {
        assertThrows(IllegalStateException.class, () -> a.transferTo(b, 10_001));
        assertEquals(10_000, a.getBalance());
        assertEquals(2_000, b.getBalance());
    }

    @Test
    void 이체할_금액과_상대를_검사한다() {
        assertThrows(IllegalArgumentException.class, () -> a.transferTo(b, 0));
        assertThrows(IllegalArgumentException.class, () -> a.transferTo(b, -1));
        assertThrows(IllegalArgumentException.class, () -> a.transferTo(a, 1));
        assertThrows(IllegalArgumentException.class, () -> a.transferTo(null, 1));
        assertEquals(10_000, a.getBalance());
        assertEquals(2_000, b.getBalance());
    }

    @Test
    void 양수만_입금하고_표현_가능한_한계를_넘기지_않는다() {
        b.deposit(3_000);
        assertEquals(5_000, b.getBalance());
        assertThrows(IllegalArgumentException.class, () -> b.deposit(0));
        assertThrows(IllegalArgumentException.class, () -> b.deposit(-1));
        assertThrows(ArithmeticException.class, () -> b.deposit(Long.MAX_VALUE));
        assertEquals(5_000, b.getBalance());
    }
}
