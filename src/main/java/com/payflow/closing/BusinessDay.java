package com.payflow.closing;

import java.time.*;
import java.util.List;
import java.util.Set;

/** 휴무일은 업무 담당자가 정한 목록을 주입한다. 영업일의 경계는 이 실습에서 한국 자정이다. */
public record BusinessDay(Set<LocalDate> holidays) {
    public record Entry(Instant bookedAt, long won) {}
    public record Totals(LocalDate businessDate, int count, long won) {}
    public record Run(Instant executedAt, Totals totals) {}

    public BusinessDay { holidays = Set.copyOf(holidays); }

    private boolean isOpen(LocalDate day) {
        return day.getDayOfWeek().getValue() <= 5 && !holidays.contains(day);
    }

    public LocalDate next(LocalDate day) {
        do {
            day = day.plusDays(1);
        } while (!isOpen(day));
        return day;
    }

    public Run close(LocalDate date, List<Entry> ledger, Clock clock) {
        if (!isOpen(date)) throw new IllegalArgumentException("휴무일");
        Instant now = clock.instant();
        ZoneId zone = ZoneId.of("Asia/Seoul");
        Instant start = date.atStartOfDay(zone).toInstant();
        Instant end = date.plusDays(1).atStartOfDay(zone).toInstant();
        if (now.isBefore(end)) throw new IllegalStateException("업무일 진행 중");
        int count = 0;
        long won = 0;
        for (Entry entry : ledger) {
            Instant time = entry.bookedAt();
            if (!time.isBefore(start) && time.isBefore(end)) {
                count++;
                won = Math.addExact(won, entry.won());
            }
        }
        return new Run(now, new Totals(date, count, won));
    }
}
