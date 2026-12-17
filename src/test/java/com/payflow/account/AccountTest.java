package com.payflow.account;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AccountTest {

    @Test
    void 출금한_금액만큼_잔액이_줄어든다() {
        Account account = new Account(10_000);

        account.withdraw(3_000);

        assertEquals(7_000, account.getBalance());
    }

    @Test
    void 잔액을_전부_출금할_수_있다() {
        Account account = new Account(10_000);

        account.withdraw(10_000);

        assertEquals(0, account.getBalance());
    }

    @Test
    void 잔액보다_1원_더_출금하면_거절하고_잔액을_유지한다() {
        Account account = new Account(10_000);

        assertThrows(IllegalStateException.class, () -> account.withdraw(10_001));

        assertEquals(10_000, account.getBalance());
    }

    @Test
    void 출금액이_0원이면_거절한다() {
        Account account = new Account(10_000);

        assertThrows(IllegalArgumentException.class, () -> account.withdraw(0));

        assertEquals(10_000, account.getBalance());
    }

    @Test
    void 음수를_출금해도_잔액이_늘어나지_않는다() {
        Account account = new Account(10_000);

        assertThrows(IllegalArgumentException.class, () -> account.withdraw(-1_000));

        assertEquals(10_000, account.getBalance());
    }

    @Test
    void 초기_잔액이_음수인_계좌를_만들_수_없다() {
        assertThrows(IllegalArgumentException.class, () -> new Account(-1));
    }
}
