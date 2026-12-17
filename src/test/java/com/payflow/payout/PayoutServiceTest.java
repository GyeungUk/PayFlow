package com.payflow.payout;

import com.payflow.bank.Bank;
import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static com.payflow.payout.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class PayoutServiceTest {
    private final Payment scholarship =
            new Payment("PAY-001", "school", "student", 100_000);
    private final String url = memoryUrl();
    private final JdbcBank bank = openBank(memoryUrl());

    private String memoryUrl() {
        return "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    }

    private JdbcBank openBank(String bankUrl) {
        JdbcBank ledger = new JdbcBank(bankUrl);
        ledger.open("school", 1_000_000);
        ledger.open("student", 20_000);
        return ledger;
    }

    @Test
    void 입금_직후_응답을_잃어도_재시작_후_조회만으로_복구한다(@TempDir Path dir) {
        String payoutUrl = "jdbc:h2:file:" + dir.resolve("payout");
        String bankUrl = "jdbc:h2:file:" + dir.resolve("bank");
        JdbcBank original = openBank(bankUrl);
        Network network = new Network(original) {
            @Override
            public Result send(Payment payment) throws TimeoutException {
                // 송금 직전에 별도 연결로 저장 여부를 확인한다.
                var observer = new PayoutService(payoutUrl, original);
                assertEquals(List.of(scholarship), observer.pending());
                original.send(payment);
                throw new TimeoutException("입금 후 응답 유실");
            }
        };
        var service = new PayoutService(payoutUrl, network);
        assertEquals(CHECKING, service.submit(scholarship));
        assertEquals(120_000, original.balance("student"));

        JdbcBank reopened = new JdbcBank(bankUrl);
        Network restored = new Network(reopened);
        var restarted = new PayoutService(payoutUrl, restored);
        assertEquals(List.of(scholarship), restarted.pending());
        assertEquals(PAID, restarted.reconcile("PAY-001"));
        assertEquals(0, restored.sends.get());
        assertTrue(restarted.pending().isEmpty());
        assertEquals(120_000, reopened.balance("student"));
        assertEquals(900_000, reopened.balance("school"));
        assertEquals(1, reopened.entries("PAY-001"));
    }

    @Test
    void 은행_도착_전_끊기면_자동으로_보내지_않고_명시적_재시도만_허용한다() {
        Network lost = new Network(bank);
        lost.offline = true;
        var service = new PayoutService(url, lost);
        assertEquals(CHECKING, service.submit(scholarship));
        assertEquals(CHECKING, service.submit(scholarship));
        assertEquals(1, lost.sends.get());
        assertEquals(20_000, bank.balance("student"));

        Network restored = new Network(bank);
        var restarted = new PayoutService(url, restored);
        assertEquals(CHECKING, restarted.reconcile("PAY-001"));
        assertEquals(0, restored.sends.get());
        assertEquals(PAID, restarted.retry("PAY-001"));
        assertEquals(PAID, restarted.retry("PAY-001"));
        assertEquals(1, restored.sends.get());
        assertEquals(120_000, bank.balance("student"));
        assertEquals(1, bank.entries("PAY-001"));
    }

    @Test
    void 조회도_실패하면_재시도_버튼을_눌러도_다시_보내지_않는다() {
        Network network = new Network(bank);
        network.offline = true;
        var service = new PayoutService(url, network);
        assertEquals(CHECKING, service.submit(scholarship));
        assertEquals(CHECKING, service.reconcile("PAY-001"));
        assertEquals(CHECKING, service.retry("PAY-001"));
        assertEquals(List.of(scholarship), service.pending());
        assertEquals(1, network.sends.get());
        assertEquals(0, bank.entries("PAY-001"));
    }

    @Test
    void 거절_결과를_기억하고_같은_ID로_내용을_바꿀_수_없다() {
        Network network = new Network(bank);
        var service = new PayoutService(url, network);
        Payment wrong = new Payment("PAY-001", "school", "missing", 100_000);
        assertEquals(REJECTED, service.submit(wrong));
        bank.open("missing", 0);
        assertEquals(REJECTED, service.submit(wrong));
        assertEquals(REJECTED, service.retry("PAY-001"));
        assertThrows(IllegalArgumentException.class, () -> service.submit(scholarship));
        assertThrows(IllegalArgumentException.class, () -> service.reconcile("UNKNOWN"));
        assertEquals(1, network.sends.get());
        assertEquals(0, bank.balance("missing"));
        assertTrue(service.pending().isEmpty());
    }

    @Test
    void 두_서비스가_동시에_접수해도_한_번만_은행을_호출한다() throws Exception {
        Network network = new Network(bank);
        var first = new PayoutService(url, network);
        var second = new PayoutService(url, network);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> {
                start.await();
                return first.submit(scholarship);
            });
            var b = executor.submit(() -> {
                start.await();
                return second.submit(scholarship);
            });
            start.countDown();
            assertNotEquals(REJECTED, a.get(10, TimeUnit.SECONDS));
            assertNotEquals(REJECTED, b.get(10, TimeUnit.SECONDS));
        }
        assertEquals(PAID, first.status("PAY-001"));
        assertEquals(1, network.sends.get());
        assertEquals(1, bank.entries("PAY-001"));
    }

    @Test
    void 뒤늦은_시간_초과가_먼저_확인된_입금_결과를_덮어쓰지_않는다() {
        var observer = new PayoutService(url, bank);
        Network delayed = new Network(bank) {
            @Override
            public Result send(Payment payment) throws TimeoutException {
                bank.send(payment);
                assertEquals(PAID, observer.reconcile(payment.id()));
                throw new TimeoutException("뒤늦은 시간 초과");
            }
        };
        var service = new PayoutService(url, delayed);
        assertEquals(PAID, service.submit(scholarship));
        assertEquals(PAID, service.status("PAY-001"));
    }

    private static class Network implements Bank {
        private final Bank delegate;
        private final AtomicInteger sends = new AtomicInteger();
        private boolean offline;

        Network(Bank delegate) {
            this.delegate = delegate;
        }

        @Override
        public Result send(Payment payment) throws TimeoutException {
            sends.incrementAndGet();
            if (offline) {
                throw new TimeoutException("은행 도착 전 연결 끊김");
            }
            return delegate.send(payment);
        }

        @Override
        public Optional<Result> lookup(Payment payment) throws TimeoutException {
            if (offline) {
                throw new TimeoutException("조회 응답 없음");
            }
            return delegate.lookup(payment);
        }
    }
}
