package com.payflow.closing;

import java.util.*;

/** 같은 결제 주기에 속한 모의 은행 사이의 입금 완료 건만 입력한다. 양수는 받을 금액이다. */
public final class NetSettlement {
    public record Transfer(String id, String fromBank, String toBank, long won) {
        public Transfer {
            if (id.isBlank() || fromBank.isBlank() || toBank.isBlank()
                    || fromBank.equals(toBank) || won <= 0) throw new IllegalArgumentException();
        }
    }

    public record Balance(long received, long sent) {
        public long net() { return Math.subtractExact(received, sent); }
    }

    public static Map<String, Balance> calculate(List<Transfer> transfers) {
        var totals = new HashMap<String, Balance>();
        var ids = new HashSet<String>();
        for (Transfer t : transfers) {
            if (!ids.add(t.id())) throw new IllegalArgumentException("이중 집계");
            totals.merge(t.fromBank(), new Balance(0, t.won()), NetSettlement::add);
            totals.merge(t.toBank(), new Balance(t.won(), 0), NetSettlement::add);
        }
        return Map.copyOf(totals);
    }

    private static Balance add(Balance a, Balance b) {
        return new Balance(Math.addExact(a.received(), b.received()),
                Math.addExact(a.sent(), b.sent()));
    }

    public static Set<String> differences(List<Transfer> transfers, Map<String, Long> settled) {
        var expected = calculate(transfers);
        var banks = new TreeSet<>(settled.keySet());
        banks.addAll(expected.keySet());
        banks.removeIf(bank -> expected.containsKey(bank)
                && Objects.equals(expected.get(bank).net(), settled.get(bank)));
        return Set.copyOf(banks);
    }
}
