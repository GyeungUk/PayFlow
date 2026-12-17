package com.payflow.batch;

import com.payflow.bank.Bank;
import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import com.payflow.batch.PayoutBatch.Report;
import com.payflow.payout.PayoutService;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

import static com.payflow.payout.Status.*;

public final class ScholarshipDemo {
    public static void main(String[] args) {
        var bank = new JdbcBank(database());
        Run run = simulate(bank, database());

        print("첫 제출", run.initial());
        System.out.printf("조회 전 998번 학생 잔액 %,d원%n", run.beforeLookup());
        print("결과 조회", run.recovered());
        print("같은 명단 재제출", run.replayed());

        long entries = run.replayed().byId().keySet().stream().mapToLong(bank::entries).sum();
        System.out.printf("원장 입금 %,d건 · 학교 잔액 %,d원%n", entries, bank.balance("SCHOOL"));
    }

    static String database() {
        return "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    }

    record Run(Report initial, long beforeLookup, Report recovered, Report replayed) {}

    static Run simulate(JdbcBank bank, String payoutDb) {
        bank.open("SCHOOL", 100_000_000);
        List<Payment> rows = new ArrayList<>();
        for (int i = 1; i <= 1_000; i++) {
            String student = "STUDENT-" + i;
            if (i < 991 || i > 997) {
                bank.open(student, 20_000);
            }
            rows.add(new Payment("PAY-" + i, "SCHOOL", student, 100_000));
        }

        var service = new PayoutService(payoutDb, new LostResponses(bank));
        Report initial = new PayoutBatch(service).submit(rows);
        long beforeLookup = bank.balance("STUDENT-998");

        // 기존 지급 DB를 새 서비스에 연결하고 원래 명단의 ID로 조회한다.
        var restarted = new PayoutBatch(new PayoutService(payoutDb, bank));
        List<String> ids = rows.stream().map(Payment::id).toList();
        Report recovered = restarted.reconcile(ids);
        Report replayed = restarted.submit(rows);
        return new Run(initial, beforeLookup, recovered, replayed);
    }

    private record LostResponses(Bank bank) implements Bank {
        private static final Set<String> LOST =
                Set.of("PAY-998", "PAY-999", "PAY-1000");

        @Override
        public Result send(Payment payment) throws TimeoutException {
            Result result = bank.send(payment);
            if (LOST.contains(payment.id())) {
                throw new TimeoutException("은행 처리 후 응답 유실");
            }
            return result;
        }

        @Override
        public Optional<Result> lookup(Payment payment) throws TimeoutException {
            return bank.lookup(payment);
        }
    }

    private static void print(String label, Report report) {
        System.out.printf("%s · 완료 %d건 · 거절 %d건 · 확인 중 %d건%n",
                label, report.count(PAID), report.count(REJECTED), report.count(CHECKING));
    }
}
