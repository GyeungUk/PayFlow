package com.payflow.gateway;

import com.payflow.bank.Payment;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** 로컬 실습 전용 클라이언트. 인증값을 필드나 로그에 남기지 않는다. */
public final class LoopbackClient implements AutoCloseable {
    private final HttpClient client = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final URI base;

    public LoopbackClient(int port) {
        base = URI.create("http://127.0.0.1:" + port);
    }

    public BankReply send(BankWire wire, Payment p, String credential) {
        var request = HttpRequest.newBuilder(base.resolve("/" + wire.name()))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", wire.type())
                .header("Authorization", "Bearer " + credential)
                .POST(HttpRequest.BodyPublishers.ofString(wire.encode(p))).build();
        try {
            var reply = client.send(request, HttpResponse.BodyHandlers.ofString());
            return BankReply.decode(reply.statusCode(), reply.body(), p.id());
        } catch (IOException failure) {
            return BankReply.UNKNOWN;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return BankReply.UNKNOWN;
        }
    }

    public void close() {
        client.close();
    }
}
