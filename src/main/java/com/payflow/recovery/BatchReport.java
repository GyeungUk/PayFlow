package com.payflow.recovery;

import com.payflow.bank.Payment;

import java.util.List;

/** 명단 순서로 읽은 한 시점의 상태. 은행의 실제 원장은 별도로 확인한다. */
public record BatchReport(String batchId, List<Item> items) {
    public enum State { READY, CHECKING, PAID, REJECTED }
    public record Item(Payment payment, State state) {}

    public BatchReport {
        items = List.copyOf(items);
    }

    public int total() { return items.size(); }
    public int ready() { return count(State.READY); }
    public int checking() { return count(State.CHECKING); }
    public int paid() { return count(State.PAID); }
    public int rejected() { return count(State.REJECTED); }

    private int count(State state) {
        return (int) items.stream().filter(item -> item.state() == state).count();
    }
}
