package com.payflow.office;

import com.payflow.bank.Payment;
import com.payflow.office.AwardRegistry.Award;
import java.util.ArrayList;
import java.util.List;

/** 학교 예제 양식은 탭으로 나눈 텍스트이며 계좌는 6자리 고정이다. */
public final class RosterFile {
    public record Issue(int line, String reason) {}
    public record Review(List<Award> rows, List<Issue> errors, long total) {
        public Review { rows = List.copyOf(rows); errors = List.copyOf(errors); }
        public List<Award> verified() {
            if (!errors.isEmpty()) throw new IllegalStateException("파일을 수정해 주세요.");
            return rows;
        }
    }

    public static Review check(String text, String sender, int expectedCount, long expectedAmount) {
        var lines = text.lines().toList();
        if (lines.isEmpty() || !lines.getFirst().equals("student\tid\taccount\tamount"))
            throw new IllegalArgumentException("양식이 다릅니다.");
        var rows = new ArrayList<Award>();
        var errors = new ArrayList<Issue>();
        long total = 0;
        for (int i = 1; i < lines.size(); i++) {
            String[] fields = lines.get(i).split("\t", -1);
            try {
                if (fields.length != 4) throw new IllegalArgumentException("열 개수 오류");
                String account = fields[2];
                if (!account.matches("[0-9]{6}"))
                    throw new IllegalArgumentException("계좌는 여섯 자리");
                if (!fields[3].matches("[0-9]{1,18}"))
                    throw new IllegalArgumentException("금액 형식 오류");
                var p = new Payment(fields[1], sender, account, Long.parseLong(fields[3]));
                var award = new Award(fields[0], p);
                total = Math.addExact(total, p.amount());
                rows.add(award);
            } catch (IllegalArgumentException e) {
                errors.add(new Issue(i + 1, e.getMessage()));
            } catch (ArithmeticException e) {
                errors.add(new Issue(i + 1, "금액 합계 범위 초과"));
            }
        }
        if (rows.isEmpty() || rows.size() != expectedCount) errors.add(new Issue(1, "건수 불일치"));
        if (total != expectedAmount) errors.add(new Issue(1, "총액 불일치"));
        return new Review(rows, errors, total);
    }
}
