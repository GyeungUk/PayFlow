package com.payflow.operations;

import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import java.util.*;
import java.util.function.Function;

/** 복사한 입력과 판단 함수만 주입한다. 시험 대상은 송금 권한이 없는 계산 코드다. */
public final class ShadowRun {
    public record Input(Payment payment, long balance, long held, boolean frozen) {
        public Input {
            Objects.requireNonNull(payment);
            if (balance < 0 || held < 0 || held > balance) throw new IllegalArgumentException();
        }
    }
    public record Difference(String id, Result current, Result proposed) {}

    public static Result current(Input row) {
        if (row.frozen()) return Result.REJECTED;
        return row.balance() - row.held() >= row.payment().amount() ? Result.PAID : Result.REJECTED;
    }

    public static List<Difference> compare(List<Input> inputs, Function<Input, Result> candidate) {
        var diff = new ArrayList<Difference>();
        for (var row : List.copyOf(inputs)) {
            var expected = current(row);
            var proposed = Objects.requireNonNull(candidate.apply(row));
            if (expected != proposed)
                diff.add(new Difference(row.payment().id(), expected, proposed));
        }
        return List.copyOf(diff);
    }
}
