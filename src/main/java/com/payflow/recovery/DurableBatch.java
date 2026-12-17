package com.payflow.recovery;

import com.payflow.bank.Bank;
import com.payflow.bank.Payment;
import com.payflow.payout.PayoutService;
import com.payflow.payout.Status;

import java.util.List;

/** 요청 명단을 먼저 확정하고 은행 호출은 건별로 수행한다. */
public final class DurableBatch {
    private final ManifestStore manifests;
    private final PayoutService payouts;

    public DurableBatch(String payoutJdbcUrl, Bank bank) {
        payouts = new PayoutService(payoutJdbcUrl, bank);
        manifests = new ManifestStore(payoutJdbcUrl);
    }

    public void register(String batchId, List<Payment> rows) {
        if (batchId == null || batchId.isBlank() || batchId.length() > 128) {
            throw new IllegalArgumentException("지급 묶음 ID가 올바르지 않습니다.");
        }
        var copy = List.copyOf(rows);
        if (copy.isEmpty() || copy.stream().map(Payment::id).distinct().count() != copy.size()) {
            throw new IllegalArgumentException("명단이 비었거나 지급 ID가 중복됩니다.");
        }
        manifests.register(batchId, copy);
    }

    public List<String> unfinished() {
        return manifests.unfinished();
    }

    public BatchReport inspect(String batchId) {
        return manifests.read(batchId);
    }

    public BatchReport resume(String batchId) {
        // 한 번의 순회에서 새로 시간 초과가 난 건은 다음 조회까지 기다린다.
        for (var item : inspect(batchId).items()) {
            Payment payment = item.payment();
            switch (item.state()) {
                case READY -> payouts.submit(payment);
                case CHECKING -> payouts.reconcile(payment.id());
                case PAID, REJECTED -> { /* 이미 확정된 결과 */ }
            }
        }
        return inspect(batchId);
    }

    /** 자동 복구와 분리한 명시적 재시도. 조회 실패 시에는 송금하지 않는다. */
    public Status retry(String batchId, String paymentId) {
        var item = inspect(batchId).items().stream()
                .filter(row -> row.payment().id().equals(paymentId))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("명단에 없는 지급 ID입니다."));
        if (item.state() == BatchReport.State.READY) {
            throw new IllegalStateException("미제출 건은 resume으로 처리합니다.");
        }
        return payouts.retry(paymentId);
    }
}
