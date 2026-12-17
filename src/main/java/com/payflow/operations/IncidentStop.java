package com.payflow.operations;

import com.payflow.recovery.BatchReport;
import com.payflow.recovery.DurableBatch;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 한 제어 프로세스의 장애 대응 기록. 기동 시 정지 상태이며 확인 후에만 새 지급을 연다. */
public final class IncidentStop {
    public record Step(Instant time, String action, int unresolved) {}
    private final Clock clock;
    private final List<Step> steps = new ArrayList<>();
    private boolean open;

    public IncidentStop(Clock clock) { this.clock = clock; }

    public synchronized void stop(BatchReport report) {
        open = false;
        log("차단", report);
    }

    public synchronized void inspect(BatchReport report) { log("조사", report); }

    public synchronized void reopen(DurableBatch batch) {
        if (!batch.unfinished().isEmpty()) throw new IllegalStateException("미해결 명단");
        open = true;
        steps.add(new Step(clock.instant(), "재개", 0));
    }

    public synchronized void accept(Runnable registration) {
        if (!open) throw new IllegalStateException("신규 접수 중단");
        registration.run();
    }

    public synchronized List<Step> history() { return List.copyOf(steps); }

    private void log(String action, BatchReport r) {
        steps.add(new Step(clock.instant(), action, r.ready() + r.checking()));
    }
}
