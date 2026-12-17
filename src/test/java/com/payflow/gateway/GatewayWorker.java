package com.payflow.gateway;

import com.payflow.bank.Bank;
import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import com.payflow.recovery.DurableBatch;

import java.sql.DriverManager;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

/** 테스트 전용 자식 프로세스. */
public record GatewayWorker(JdbcBank bank) implements Bank {
    public static void main(String[] args) throws Exception {
        String url = args[0];
        try (var anchor = DriverManager.getConnection(url + ";WRITE_DELAY=0")) {
            var bank = new JdbcBank(url);
            bank.open("school", 400_000);
            for (String id : List.of("a", "b", "c")) bank.open(id, 0);
            var rows = List.of(
                    new Payment("DELAY", "school", "a", 100_000),
                    new Payment("ERROR", "school", "missing", 100_000),
                    new Payment("LOST", "school", "b", 100_000),
                    new Payment("NEXT", "school", "c", 100_000));
            var box = new ApprovalOutbox(url);
            box.approve("B", "reviewer", rows);
            var batch = new DurableBatch(url, new GatewayWorker(bank));
            box.deliver("B", batch);
            batch.resume("B");
        }
    }

    @Override
    public Result send(Payment p) throws TimeoutException {
        if (p.id().equals("LOST")) throw new TimeoutException("송신 전 단절");
        Result answer = bank.send(p);
        if (p.id().equals("DELAY")) throw new TimeoutException("응답 지연");
        if (p.id().equals("NEXT")) Runtime.getRuntime().halt(74);
        return answer;
    }

    @Override
    public Optional<Result> lookup(Payment p) {
        return bank.lookup(p);
    }
}
