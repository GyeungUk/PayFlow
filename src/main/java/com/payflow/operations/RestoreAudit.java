package com.payflow.operations;

import com.payflow.bank.Bank;
import com.payflow.bank.Payment;
import com.payflow.recovery.BatchReport;
import java.util.*;
import java.util.concurrent.TimeoutException;
import static com.payflow.recovery.BatchReport.State.*;

/** 복원 직후에는 송금 권한을 열지 않는다. 독립 보관한 승인 명단으로 유실 후보를 찾는다. */
public final class RestoreAudit {
    public record Finding(String id, String reason) {}

    public static List<Finding> inspect(List<Payment> approved, BatchReport restored, Bank bank) {
        var local = new HashMap<String, BatchReport.Item>();
        for (var row : restored.items())
            if (local.put(row.payment().id(), row) != null) throw new IllegalArgumentException();
        var checked = new HashSet<String>();
        var issues = new ArrayList<Finding>();
        for (var p : List.copyOf(approved)) {
            if (!checked.add(p.id())) throw new IllegalArgumentException("승인 목록 중복");
            var row = local.remove(p.id());
            if (row == null || !row.payment().equals(p)) {
                issues.add(new Finding(p.id(), "승인 내역과 복원본 불일치"));
                continue;
            }
            try {
                var answer = bank.lookup(p);
                if (answer.isEmpty()) {
                    issues.add(new Finding(p.id(), "은행 기록 없음, 미송금 단정 금지"));
                } else if (!answer.get().name().equals(row.state().name())) {
                    issues.add(new Finding(p.id(), row.state() + " → " + answer.get()));
                }
            } catch (TimeoutException e) {
                issues.add(new Finding(p.id(), "조회 실패"));
            }
        }
        local.keySet().stream().sorted().forEach(id -> issues.add(new Finding(id, "승인 근거 없음")));
        return List.copyOf(issues);
    }
}
