package com.payflow.recovery;

import com.payflow.bank.Bank;
import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;

import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Optional;

// 이 클래스는 CrashRecoveryTest가 시작한 별도 JVM에서만 실행한다.
public final class CrashWorker {
    static final int CRASH_EXIT = 73;
    static final String BATCH_ID = "SCHOLARSHIP-1";

    public static void main(String[] args) throws Exception {
        String bankUrl = args[0];
        String payoutUrl = args[1];

        // 연결을 유지하되 각 커밋은 JVM 종료 전에 파일로 기록한다.
        try (var bankFile = DriverManager.getConnection(bankUrl + ";WRITE_DELAY=0");
             var payoutFile = DriverManager.getConnection(payoutUrl + ";WRITE_DELAY=0")) {
            var bank = new JdbcBank(bankUrl);
            bank.open("SCHOOL", 100_000_000);
            var rows = new ArrayList<Payment>();
            for (int i = 1; i <= 1_000; i++) {
                String student = "STUDENT-" + i;
                bank.open(student, 20_000);
                rows.add(new Payment("PAY-" + i, "SCHOOL", student, 100_000));
            }

            var batch = new DurableBatch(payoutUrl, new CrashAfterCommit(bank));
            batch.register(BATCH_ID, rows);
            batch.resume(BATCH_ID);
            throw new AssertionError("500번째 지급이 종료 지점에 도달하지 않았습니다.");
        }
    }

    private record CrashAfterCommit(JdbcBank bank) implements Bank {
        @Override
        public Result send(Payment payment) {
            Result result = bank.send(payment);
            if (payment.id().equals("PAY-500") && result == Result.PAID) {
                // 은행은 커밋했지만 지급 서비스가 응답을 받기 전이다.
                Runtime.getRuntime().halt(CRASH_EXIT);
            }
            return result;
        }

        @Override
        public Optional<Result> lookup(Payment payment) {
            return bank.lookup(payment);
        }
    }
}
