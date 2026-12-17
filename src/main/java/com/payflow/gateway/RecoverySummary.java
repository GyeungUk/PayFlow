package com.payflow.gateway;

import com.payflow.recovery.BatchReport;
import com.payflow.recovery.DurableBatch;

import java.util.List;

/** 한 차례 재개 후, 지급 상태가 확정되지 않은 건을 조사 대상으로 남긴다. */
public record RecoverySummary(int paid, int rejected, List<String> review) {
    public static RecoverySummary recover(String batchId, DurableBatch batch) {
        var report = batch.resume(batchId);
        var open = report.items().stream()
                .filter(item -> item.state() == BatchReport.State.CHECKING
                        || item.state() == BatchReport.State.READY)
                .map(item -> item.payment().id())
                .toList();
        return new RecoverySummary(report.paid(), report.rejected(), open);
    }
}
