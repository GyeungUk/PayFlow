package com.payflow.closing;

import com.payflow.recovery.BatchReport.Item;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;

/** 로컬 실습 서버. 호출자는 서버에서 발급한 임시 세션으로 학교 하나에만 접근한다. */
public final class SchoolHistory implements AutoCloseable {
    public record Record(String school, String name, Item item) {}
    private final HttpServer server;
    private final Map<String, String> sessions;
    private final List<Record> records;

    public SchoolHistory(Map<String, String> sessions, List<Record> records) throws IOException {
        this.sessions = Map.copyOf(sessions);
        this.records = List.copyOf(records);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::serve);
        server.start();
    }

    public URI uri() { return URI.create("http://127.0.0.1:" + server.getAddress().getPort()); }
    public void close() { server.stop(0); }

    private void serve(HttpExchange request) throws IOException {
        try (request) {
            var headers = request.getResponseHeaders();
            headers.set("Cache-Control", "no-store");
            if (!request.getRequestMethod().equals("GET")) {
                request.sendResponseHeaders(405, -1);
                return;
            }
            String session = request.getRequestHeaders().getFirst("Authorization");
            String school = session == null ? null : sessions.get(session);
            if (school == null) {
                request.sendResponseHeaders(401, -1);
                return;
            }
            String path = request.getRequestURI().getRawPath();
            boolean csv = path.equals("/download/" + school);
            if (!csv && !path.equals("/history/" + school)) {
                request.sendResponseHeaders(403, -1);
                return;
            }

            var visible = records.stream().filter(row -> row.school().equals(school))
                    .map(Record::item).toList();
            String body = csv ? csv(visible) : json(visible);
            headers.set("Content-Type", csv ? "text/csv; charset=utf-8" : "application/json");
            if (csv) headers.set("Content-Disposition", "attachment; filename=payout.csv");
            byte[] data = body.getBytes(UTF_8);
            request.sendResponseHeaders(200, data.length);
            request.getResponseBody().write(data);
        }
    }

    // 공개 필드는 순번 대신 금액과 상태만 사용한다. 이름과 계좌를 직렬화하지 않는다.
    private static String csv(List<Item> rows) {
        var data = new StringBuilder("won,state\r\n");
        for (var row : rows) {
            data.append(row.payment().amount()).append(',').append(row.state()).append("\r\n");
        }
        return data.toString();
    }

    private static String json(List<Item> rows) {
        var data = new StringJoiner(",", "[", "]");
        for (var row : rows) {
            data.add("{\"won\":" + row.payment().amount() + ",\"state\":\"" + row.state() + "\"}");
        }
        return data.toString();
    }
}
