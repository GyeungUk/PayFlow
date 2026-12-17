package com.payflow.gateway;

import com.payflow.bank.Payment;

/** 모의 은행의 한 출금 계좌. 계좌 확인과 입금 시점 사이에 상태가 바뀔 수 있다. */
public final class TransferHold {
    public enum State { HELD, POSTED, RELEASED }
    public record Outcome(State state, String reason, long available) {}

    private final Payment payment;
    private final long balance;
    private State state = State.HELD;
    private String reason = "";

    public TransferHold(Payment payment, long balance) {
        if (balance < payment.amount()) throw new IllegalArgumentException("잔액 부족");
        this.payment = payment;
        this.balance = balance;
    }

    public synchronized Outcome inspect() {
        long available = state == State.RELEASED
                ? balance : balance - payment.amount();
        return new Outcome(state, reason, available);
    }

    public synchronized Outcome respond(String id, BankReply reply, String declineCode) {
        if (!payment.id().equals(id)) throw new IllegalArgumentException("거래 불일치");
        if (state != State.HELD) return inspect();
        if (reply == BankReply.PAID) {
            state = State.POSTED;
        } else if (reply == BankReply.DECLINED) {
            if (declineCode == null || declineCode.isBlank()) {
                throw new IllegalArgumentException("거절 사유 누락");
            }
            reason = declineCode;
            state = State.RELEASED;
        }
        return inspect();
    }
}
