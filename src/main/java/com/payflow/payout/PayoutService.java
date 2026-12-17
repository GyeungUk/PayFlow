package com.payflow.payout;

import com.payflow.bank.Bank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

public final class PayoutService {
    private final PayoutStore store;
    private final Bank bank;

    public PayoutService(String jdbcUrl, Bank bank) {
        this.bank = Objects.requireNonNull(bank);
        this.store = new PayoutStore(jdbcUrl);
    }

    public Status submit(Payment payment) {
        // 은행을 호출하기 전에 지급 ID와 요청 내용을 별도 DB에 확정한다.
        if (!store.insert(payment)) {
            var saved = store.find(payment.id());
            if (!saved.payment().equals(payment)) {
                throw new IllegalArgumentException(
                        "같은 지급 ID의 요청 내용이 다릅니다.");
            }
            return saved.status();
        }
        return send(payment);
    }

    private Status send(Payment payment) {
        try {
            Result result = bank.send(payment);
            return store.finish(payment.id(), result);
        } catch (TimeoutException e) {
            // 이미 입금되었을 수 있다. 확인된 상태를 덮어쓰지 않는다.
            return status(payment.id());
        }
    }

    public Status reconcile(String id) {
        return check(id, false);
    }

    public Status retry(String id) {
        return check(id, true);
    }

    private Status check(String id, boolean allowResend) {
        var saved = store.find(id);
        if (saved.status() != Status.CHECKING) {
            return saved.status();
        }
        try {
            Optional<Result> result = bank.lookup(saved.payment());
            if (result.isPresent()) {
                return store.finish(id, result.get());
            }
            if (allowResend) {
                return send(saved.payment());
            }
        } catch (TimeoutException e) {
            // 조회가 실패했다면 은행에 내역이 없다고 단정할 수 없다.
            return status(id);
        }
        return status(id);
    }

    public Status status(String id) {
        return store.find(id).status();
    }

    public List<Payment> pending() {
        return store.pending();
    }
}
