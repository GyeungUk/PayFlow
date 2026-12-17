package com.payflow.closing;

import com.payflow.recovery.BatchReport;
import com.payflow.recovery.BatchReport.Item;
import java.util.*;

import static com.payflow.recovery.BatchReport.State.*;

/** 같은 범위의 독립된 두 스냅샷을 대조한다. 비교 중에는 어느 쪽도 수정하지 않는다. */
public final class Reconciliation {
    public enum Kind { LOCAL_ONLY, BANK_ONLY, ACCOUNT, AMOUNT, STATUS }
    public record Difference(String paymentId, Kind kind, Item local, Item bank) {}

    public static List<Difference> compare(BatchReport local, List<Item> external) {
        var left = index(local.items());
        var right = index(external);
        var result = new ArrayList<Difference>();
        for (var entry : left.entrySet()) {
            String id = entry.getKey();
            Item own = entry.getValue();
            Item bank = right.remove(id);
            Kind kind = classify(own, bank);
            if (kind != null) result.add(new Difference(id, kind, own, bank));
        }
        right.forEach((id, bank) -> result.add(new Difference(id, Kind.BANK_ONLY, null, bank)));
        return List.copyOf(result);
    }

    private static Kind classify(Item own, Item bank) {
        if (bank == null) return own.state() == READY ? null : Kind.LOCAL_ONLY;
        var p = own.payment();
        var q = bank.payment();
        if (!p.from().equals(q.from()) || !p.to().equals(q.to())) return Kind.ACCOUNT;
        if (p.amount() != q.amount()) return Kind.AMOUNT;
        if (own.state() != bank.state()) return Kind.STATUS;
        return null;
    }

    private static Map<String, Item> index(List<Item> items) {
        var byId = new LinkedHashMap<String, Item>();
        for (Item item : items) {
            if (byId.putIfAbsent(item.payment().id(), item) != null) {
                throw new IllegalArgumentException("명세에 지급 ID가 중복됩니다.");
            }
        }
        return byId;
    }
}
