package com.payflow.operations;

import com.payflow.bank.*;
import com.payflow.closing.*;
import com.payflow.gateway.ApprovalOutbox;
import com.payflow.office.*;
import com.payflow.recovery.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import static com.payflow.recovery.BatchReport.State.*;

/** 두 모의 은행에 학교가 절반씩 예치한 장학금. 외부로 통신하지 않는다. */
public final class ScholarshipClose {
    public record Report(List<ApprovalDesk.Decision> history, BatchReport first, BatchReport last,
                         ClosingSummary summary, List<Reconciliation.Difference> differences,
                         Map<String, Long> paidByBank, int sends, int lookups) {}

    private static String db() {
        return "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    }

    private static final class Route implements Bank {
        final Map<String, JournalBank> banks = Map.of("A", new JournalBank(db()), "B", new JournalBank(db()));
        int sends, lookups;

        JournalBank bank(Payment p) { return banks.get(p.to().substring(0, 1)); }

        public Result send(Payment p) throws TimeoutException {
            sends++;
            if (p.id().equals("P1000")) throw new TimeoutException("모의 통신 중단");
            Result result = bank(p).send(p);
            if (p.id().equals("P500")) throw new TimeoutException("입금 후 응답 유실");
            return result;
        }

        public Optional<Result> lookup(Payment p) {
            lookups++;
            return bank(p).lookup(p);
        }
    }

    public static Report run() {
        var route = new Route();
        route.banks.values().forEach(bank -> bank.open("school", 50_000_000));
        var awards = IntStream.rangeClosed(1, 1_000).mapToObj(i -> {
            String recipient = (i % 2 == 1 ? "A" : "B") + i;
            var p = new Payment("P" + i, "school", recipient, 100_000);
            if (i != 999) route.bank(p).open(recipient, 20_000);
            return new AwardRegistry.Award("student" + i, p);
        }).toList();
        String schoolDb = db();
        var registry = new AwardRegistry(schoolDb);
        var rows = registry.register(new AwardRegistry.Cycle("S", "2026-2", "merit", 1), awards);
        var office = new ApprovalDesk(schoolDb);
        office.grant("writer", "S", "school", ApprovalDesk.Role.AUTHOR);
        office.grant("reviewer", "S", "school", ApprovalDesk.Role.APPROVER);
        int revision = office.submit("writer", "S", "END", rows);
        var due = Instant.parse("2026-12-16T00:00:00Z");
        office.approve("reviewer", "END", revision, due);
        var claimed = office.claim("END", revision, due);

        var outbox = new ApprovalOutbox(schoolDb);
        outbox.approve("END", "reviewer", claimed);
        var batch = new DurableBatch(db(), route);
        outbox.deliver("END", batch);
        outbox.deliver("END", batch);
        var first = batch.resume("END");
        var last = batch.resume("END");
        var external = new ArrayList<BatchReport.Item>();
        var byBank = new TreeMap<String, Long>();
        for (var p : claimed) {
            JournalBank bank = route.bank(p);
            var answer = bank.lookup(p);
            var posted = answer.orElse(null) == Result.PAID;
            if (bank.entries(p.id()) != (posted ? 1 : 0)) throw new IllegalStateException(p.id());
            if (!p.id().equals("P999") && bank.balance(p.to()) != (posted ? 120_000 : 20_000))
                throw new IllegalStateException("수취 금액 불일치 " + p.id());
            answer.ifPresent(result -> external.add(new BatchReport.Item(p, posted ? PAID : REJECTED)));
            if (posted) byBank.merge(p.to().substring(0, 1), p.amount(), Math::addExact);
        }
        route.banks.forEach((name, bank) -> {
            if (bank.balance("school") + byBank.get(name) != 50_000_000)
                throw new IllegalStateException("자금 불일치 " + name);
        });
        var differences = Reconciliation.compare(last, external);
        var carry = List.of(new ClosingSummary.Carry("P1000", "운영 담당", "은행 결과 미확인"));
        var close = ClosingSummary.of(last, 100_000_000, carry);
        return new Report(office.history("reviewer", "END"), first, last, close, differences,
                Map.copyOf(byBank), route.sends, route.lookups);
    }

    public static void main(String[] args) {
        Report report = run();
        System.out.println("승인 근거 " + report.history());
        System.out.printf("승인 %,d원 · 완료 %,d원 · 거절 %,d원 · 확인 중 %,d원%n",
                report.summary.approvedWon(), report.summary.amount(PAID),
                report.summary.amount(REJECTED), report.summary.amount(CHECKING));
        System.out.println("은행별 입금액 " + new TreeMap<>(report.paidByBank()));
        System.out.println("이월 " + report.summary.carry());
    }
}
