package com.payflow.closing;

import com.payflow.recovery.BatchReport;
import java.time.*;
import java.util.Map;

import static com.payflow.recovery.BatchReport.State.CHECKING;

/** 한 지급 묶음의 연속된 샘플을 평가한다. 전송이나 외부 알림 출력을 수행하지 않는다. */
public record PendingMonitor(int countLimit, long wonLimit, Duration ageLimit) {
    public enum Change { OPEN, UNCHANGED, CLEAR }
    public record Sample(int count, long won, Duration oldest, boolean firing, Change change) {}

    public PendingMonitor {
        if (countLimit <= 0 || wonLimit <= 0 || !ageLimit.isPositive()) {
            throw new IllegalArgumentException("양수 기준이 필요합니다.");
        }
    }

    public Sample inspect(BatchReport batch, Map<String, Instant> waitingSince,
                          Instant now, boolean wasFiring) {
        int count = 0;
        long won = 0;
        Duration oldest = Duration.ZERO;
        for (var row : batch.items()) {
            if (row.state() != CHECKING) continue;
            Instant start = waitingSince.get(row.payment().id());
            if (start == null || start.isAfter(now)) {
                throw new IllegalArgumentException("확인 시작 시각 오류");
            }
            count++;
            won = Math.addExact(won, row.payment().amount());
            Duration age = Duration.between(start, now);
            if (age.compareTo(oldest) > 0) oldest = age;
        }
        boolean firing = count >= countLimit || won >= wonLimit
                || oldest.compareTo(ageLimit) >= 0;
        Change change = firing == wasFiring ? Change.UNCHANGED
                : firing ? Change.OPEN : Change.CLEAR;
        return new Sample(count, won, oldest, firing, change);
    }
}
