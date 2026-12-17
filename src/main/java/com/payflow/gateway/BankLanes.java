package com.payflow.gateway;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;

/** 기관마다 대기열 없이 실행 한도를 따로 둔다. 실제 전송에도 별도 타임아웃이 필요하다. */
public final class BankLanes implements AutoCloseable {
    private final Map<String, ThreadPoolExecutor> pools = new HashMap<>();

    public BankLanes(Set<String> banks, int limit) {
        for (String bank : banks) {
            var pool = new ThreadPoolExecutor(limit, limit, 30, TimeUnit.SECONDS,
                    new SynchronousQueue<>(), Thread.ofVirtual().factory());
            pools.put(bank, pool);
        }
    }

    public BankReply call(String bank, Duration budget, Callable<BankReply> send)
            throws InterruptedException {
        var pool = pools.get(bank);
        if (pool == null || budget.isNegative() || budget.isZero()) {
            throw new IllegalArgumentException();
        }
        long nanos = budget.toNanos();
        Future<BankReply> task = pool.submit(send);
        try {
            return task.get(nanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException | ExecutionException uncertain) {
            task.cancel(true);
            return BankReply.UNKNOWN;
        } catch (InterruptedException e) {
            task.cancel(true);
            throw e;
        }
    }

    public void close() {
        pools.values().forEach(ExecutorService::shutdownNow);
    }
}
