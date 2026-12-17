package com.payflow.closing;

import com.payflow.recovery.BatchReport;
import com.payflow.recovery.BatchReport.State;
import java.util.*;

import static com.payflow.recovery.BatchReport.State.*;

/** 명단이 승인받은 버전인지 확인한 뒤 호출한다. 미제출과 확인 중은 담당자를 지정해 이월한다. */
public final class ClosingSummary {
    public record Carry(String paymentId, String owner, String reason) {
        public Carry {
            if (paymentId.isBlank() || owner.isBlank() || reason.isBlank()) {
                throw new IllegalArgumentException("이월 근거가 필요합니다.");
            }
        }
    }

    private final long approvedWon;
    private final Map<State, Long> amounts;
    private final List<Carry> carry;

    private ClosingSummary(long approvedWon, Map<State, Long> amounts, List<Carry> carry) {
        this.approvedWon = approvedWon;
        this.amounts = Map.copyOf(amounts);
        this.carry = List.copyOf(carry);
    }

    public long approvedWon() { return approvedWon; }
    public long amount(State state) { return amounts.getOrDefault(state, 0L); }
    public List<Carry> carry() { return carry; }

    public static ClosingSummary of(BatchReport local, long approvedWon, List<Carry> carry) {
        var amounts = new EnumMap<State, Long>(State.class);
        var ids = new HashSet<String>();
        var open = new HashSet<String>();
        long total = 0;
        for (var row : local.items()) {
            var p = row.payment();
            if (!ids.add(p.id())) throw new IllegalArgumentException("중복 지급 ID");
            amounts.merge(row.state(), p.amount(), Math::addExact);
            total = Math.addExact(total, p.amount());
            if (row.state() == READY || row.state() == CHECKING) open.add(p.id());
        }
        if (total != approvedWon) throw new IllegalArgumentException("승인 총액 불일치");

        var assignments = List.copyOf(carry);
        for (Carry caseFile : assignments) {
            if (!open.remove(caseFile.paymentId())) {
                throw new IllegalArgumentException("이월 대상이 아니거나 중복 지정된 건입니다.");
            }
        }
        if (!open.isEmpty()) throw new IllegalArgumentException("이월 담당자 누락");
        return new ClosingSummary(approvedWon, amounts, assignments);
    }
}
