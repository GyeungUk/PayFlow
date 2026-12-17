package com.payflow.batch;

import com.payflow.bank.Payment;
import com.payflow.payout.PayoutService;
import com.payflow.payout.Status;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

public final class PayoutBatch {
    private final PayoutService service;

    public PayoutBatch(PayoutService service) {
        this.service = service;
    }

    public Report submit(List<Payment> rows) {
        // 명단 안에 같은 ID로 다른 요청이 있으면 첫 송금 전에 중단한다.
        Map<String, Payment> unique = new LinkedHashMap<>();
        for (Payment row : rows) {
            Payment previous = unique.putIfAbsent(row.id(), row);
            if (previous != null && !previous.equals(row)) {
                throw new IllegalArgumentException("ID 충돌 " + row.id());
            }
        }

        Map<String, Status> results = new LinkedHashMap<>();
        for (Payment payment : unique.values()) {
            results.put(payment.id(), service.submit(payment));
        }
        return new Report(results);
    }

    public Report reconcile(Collection<String> ids) {
        Map<String, Status> results = new LinkedHashMap<>();
        for (String id : new LinkedHashSet<>(ids)) {
            // 확정된 건은 지급 DB에서 끝나고, 미확정 건만 은행에 조회한다.
            results.put(id, service.reconcile(id));
        }
        return new Report(results);
    }

    public record Report(Map<String, Status> byId) {
        public Report {
            byId = Collections.unmodifiableMap(new LinkedHashMap<>(byId));
        }

        public int count(Status status) {
            return Collections.frequency(byId.values(), status);
        }
    }
}
