package com.payflow.recovery;

import com.payflow.bank.Bank;
import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LostResponseTest {
    private static final Payment PAYMENT = new Payment("PAY-500", "school", "student", 100_000);
    private static final Duration LIMIT = Duration.ofSeconds(5);

    @Test
    void 은행_커밋_뒤_HTTP_응답이_끊겨도_재송금_없이_조회로_복구한다() throws Exception {
        var ledger = new JdbcBank(memoryUrl());
        ledger.open("school", 300_000);
        ledger.open("student", 20_000);
        var sends = new AtomicInteger();
        var lookups = new AtomicInteger();

        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String body = new String(exchange.getRequestBody().readAllBytes(), UTF_8);
                if (!exchange.getRequestMethod().equals("POST") || !body.equals(encode(PAYMENT))) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                switch (exchange.getRequestURI().getPath()) {
                    case "/send" -> {
                        sends.incrementAndGet();
                        Result result = ledger.send(PAYMENT);
                        // 정상 응답 길이를 알린 뒤 본문을 보내기 전에 연결을 닫는다.
                        exchange.sendResponseHeaders(200, result.name().length());
                    }
                    case "/lookup" -> {
                        lookups.incrementAndGet();
                        String result = ledger.lookup(PAYMENT).map(Result::name).orElse("");
                        byte[] bytes = result.getBytes(UTF_8);
                        exchange.sendResponseHeaders(200, bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                    default -> exchange.sendResponseHeaders(404, -1);
                }
            }
        });
        server.start();
        try (var client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(LIMIT).build()) {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            var batch = new DurableBatch(memoryUrl(), new HttpBank(client, uri));
            batch.register("B1", List.of(PAYMENT));

            assertEquals(1, batch.resume("B1").checking());
            assertEquals(1, batch.inspect("B1").checking());
            assertEquals(120_000, ledger.balance("student"));
            assertEquals(0, lookups.get());

            assertEquals(1, batch.resume("B1").paid());
            assertEquals(1, sends.get());
            assertEquals(1, lookups.get());
            assertEquals(1, ledger.entries(PAYMENT.id()));
            assertEquals(200_000, ledger.balance("school"));
            assertEquals(120_000, ledger.balance("student"));
            System.out.printf("HTTP 응답 유실 · 송금 %d회 · 조회 %d회 · 학생 잔액 %,d원%n",
                    sends.get(), lookups.get(), ledger.balance("student"));
        } finally {
            server.stop(0);
        }
    }

    private static String memoryUrl() {
        return "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    }

    private static String encode(Payment p) {
        return String.join("|", p.id(), p.from(), p.to(), Long.toString(p.amount()));
    }

    private record HttpBank(HttpClient client, URI uri) implements Bank {
        @Override
        public Result send(Payment payment) throws TimeoutException {
            return Result.valueOf(post("/send", payment));
        }

        @Override
        public Optional<Result> lookup(Payment payment) throws TimeoutException {
            String result = post("/lookup", payment);
            return result.isEmpty() ? Optional.empty() : Optional.of(Result.valueOf(result));
        }

        private String post(String path, Payment payment) throws TimeoutException {
            var request = HttpRequest.newBuilder(uri.resolve(path)).timeout(LIMIT)
                    .POST(HttpRequest.BodyPublishers.ofString(encode(payment))).build();
            try {
                var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode());
                return response.body();
            } catch (HttpTimeoutException e) {
                throw new AssertionError("응답 유실 대신 테스트 제한 시간에 도달했습니다.", e);
            } catch (IOException e) {
                // Bank에서 응답을 받지 못한 경우를 나타내는 예외로 변환한다.
                var unknown = new TimeoutException("HTTP 응답 유실");
                unknown.initCause(e);
                throw unknown;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
    }
}
