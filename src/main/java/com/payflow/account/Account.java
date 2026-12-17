package com.payflow.account;

public class Account {
    private long balance; // 원 단위 잔액

    public Account(long initialBalance) {
        if (initialBalance < 0) {
            throw new IllegalArgumentException("초기 잔액은 0원 이상이어야 합니다.");
        }
        this.balance = initialBalance;
    }

    public void withdraw(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("출금액은 0원보다 커야 합니다.");
        }
        if (amount > balance) {
            throw new IllegalStateException("잔액이 부족합니다.");
        }
        balance -= amount;
    }

    public long getBalance() {
        return balance;
    }

    public void deposit(long amount) {
        balance = balanceAfterDeposit(amount);
    }

    // 두 계좌를 한 스레드에서 독점하는 동안에만 사용한다.
    public void transferTo(Account target, long amount) {
        if (target == null || target == this) {
            throw new IllegalArgumentException("다른 계좌를 지정해야 합니다.");
        }
        long next = target.balanceAfterDeposit(amount);
        withdraw(amount);
        target.balance = next;
    }

    private long balanceAfterDeposit(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("입금액은 0원보다 커야 합니다.");
        }
        return Math.addExact(balance, amount);
    }
}
