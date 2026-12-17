package com.payflow.gateway;

import com.sun.net.httpserver.HttpServer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static java.nio.charset.StandardCharsets.UTF_8;

/** 계약 테스트용 자식 JVM. 클라이언트 인코더를 재사용하지 않는다. */
final class FakeEndpoint implements AutoCloseable {
    private final Process child;
    private final BufferedReader channel;
    final int port;
    final String valid;
    final LoopbackClient client;

    FakeEndpoint() throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin", "java");
        var cp = FakeEndpoint.class.getProtectionDomain().getCodeSource().getLocation();
        child = new ProcessBuilder(java.toString(), "-cp", Path.of(cp.toURI()).toString(),
                FakeEndpoint.class.getName()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        channel = child.inputReader(UTF_8);
        try {
            port = Integer.parseInt(channel.readLine());
            valid = channel.readLine();
            client = new LoopbackClient(port);
        } catch (Exception error) {
            child.destroyForcibly();
            throw error;
        }
    }

    public void close() throws Exception {
        child.getOutputStream().close();
        if (!child.waitFor(5, TimeUnit.SECONDS)) child.destroyForcibly();
        client.close();
        channel.close();
    }

    int count() throws Exception {
        child.getOutputStream().write(1);
        child.getOutputStream().flush();
        return Integer.parseInt(channel.readLine());
    }

    public static void main(String[] args) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String credential = UUID.randomUUID().toString();
        var accepted = new AtomicInteger();
        server.createContext("/", exchange -> {
            try (exchange) {
                var headers = exchange.getRequestHeaders();
                String auth = headers.getFirst("Authorization");
                String type = headers.getFirst("Content-Type");
                String route = exchange.getRequestURI().getPath();
                String body = new String(exchange.getRequestBody().readAllBytes(), UTF_8);
                if (!("Bearer " + credential).equals(auth)) {
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                String id = switch (body) {
                    case "ref=P1&from=school&to=A%26B&won=100000" ->
                            route.equals("/FORM") && "application/x-www-form-urlencoded".equals(type)
                                    ? "P1" : "";
                    case "P2\tA&B\tschool\t100000" ->
                            route.equals("/TAB") && "text/plain".equals(type) ? "P2" : "";
                    case "DROP\tkim\tschool\t100000" -> "DROP";
                    case "NO\tkim\tschool\t100000" -> "NO";
                    case "WAIT\tkim\tschool\t100000" -> "WAIT";
                    case "ODD\tkim\tschool\t100000" -> "ODD";
                    default -> "";
                };
                if (id.isEmpty() || !exchange.getRequestMethod().equals("POST")) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                accepted.incrementAndGet();
                String response = switch (id) {
                    case "NO" -> "41:NO";
                    case "WAIT" -> "09:WAIT";
                    case "ODD" -> "?";
                    default -> "00:" + id;
                };
                byte[] bytes = response.getBytes(UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                if (!id.equals("DROP")) exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        System.out.println(server.getAddress().getPort());
        System.out.println(credential);
        while (System.in.read() != -1) System.out.println(accepted.get());
        server.stop(0);
    }
}
