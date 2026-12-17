package com.payflow.closing;

import com.payflow.bank.JdbcBank;
import com.payflow.bank.Result;
import com.payflow.recovery.BatchReport;
import com.payflow.recovery.BatchReport.Item;

import java.util.List;
import java.util.Optional;

/** 권한 확인을 마친 명단 한 개를 입력받는다. 개인정보 없이 지급 번호와 대조 결과만 반환한다. */
public record PaymentTrace(String paymentId, BatchReport.State accepted,
                           Optional<Result> bankResponse, long ledgerEntries,
                           Optional<Reconciliation.Kind> difference) {
    public static PaymentTrace inspect(BatchReport report, String id,
                                       JdbcBank bank, List<Item> statement) {
        var item = report.items().stream()
                .filter(row -> row.payment().id().equals(id))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("명단에 없는 거래"));
        var response = bank.lookup(item.payment());
        long entries = bank.entries(id);
        var difference = Reconciliation.compare(report, statement).stream()
                .filter(issue -> issue.paymentId().equals(id))
                .map(Reconciliation.Difference::kind)
                .findFirst();
        return new PaymentTrace(id, item.state(), response, entries, difference);
    }
}
