package com.payflow.closing;

import com.payflow.bank.Payment;
import com.payflow.recovery.BatchReport.Item;
import com.payflow.recovery.BatchReport.State;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static com.payflow.recovery.BatchReport.State.*;

/** 모의 은행 결과 파일. 첫 행은 파일 ID, 건수, 총액이고 이후 행은 쉼표로 구분한 지급 결과다. */
public final class BankFileInbox {
    public record Receipt(String fileId, List<Item> rows, boolean replay) {
        public Receipt { rows = List.copyOf(rows); }
    }

    private final String url;

    public BankFileInbox(String url) throws SQLException {
        this.url = url;
        try (var db = DriverManager.getConnection(url); var ddl = db.createStatement()) {
            ddl.execute("""
                    CREATE TABLE IF NOT EXISTS result_files (
                        file_id VARCHAR(80) PRIMARY KEY, payload TEXT NOT NULL
                    )
                    """);
        }
    }

    public Receipt receive(String payload) throws SQLException {
        var file = parse(payload);
        String sql = "INSERT INTO result_files(file_id, payload) VALUES (?, ?)";
        try (var db = DriverManager.getConnection(url); var insert = db.prepareStatement(sql)) {
            insert.setString(1, file.fileId());
            insert.setString(2, payload);
            insert.executeUpdate();
            return file;
        } catch (SQLException e) {
            if (!"23505".equals(e.getSQLState())) throw e;
            if (!payload.equals(load(file.fileId()))) {
                throw new IllegalArgumentException("동일 파일 ID에 다른 내용입니다.", e);
            }
            return new Receipt(file.fileId(), file.rows(), true);
        }
    }

    public List<Item> read(String fileId) throws SQLException {
        return parse(load(fileId)).rows();
    }

    private String load(String fileId) throws SQLException {
        String sql = "SELECT payload FROM result_files WHERE file_id = ?";
        try (var db = DriverManager.getConnection(url); var query = db.prepareStatement(sql)) {
            query.setString(1, fileId);
            try (var rs = query.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("파일이 없습니다.");
                return rs.getString(1);
            }
        }
    }

    private static Receipt parse(String payload) {
        var lines = payload.lines().toList();
        if (lines.isEmpty()) throw new IllegalArgumentException("빈 결과 파일");
        String[] header = lines.getFirst().split(",", -1);
        if (header.length != 3 || !header[0].matches("[A-Za-z0-9_-]{1,80}")) {
            throw new IllegalArgumentException("파일 헤더 오류");
        }
        int count = Integer.parseInt(header[1]);
        if (count < 0 || count != lines.size() - 1) {
            throw new IllegalArgumentException("건수 불일치");
        }
        long total = 0;
        var rows = new ArrayList<Item>();
        var ids = new HashSet<String>();
        for (String line : lines.subList(1, lines.size())) {
            String[] f = line.split(",", -1);
            if (f.length != 5) throw new IllegalArgumentException("행 형식 오류");
            var payment = new Payment(f[0], f[1], f[2], Long.parseLong(f[3]));
            if (!ids.add(payment.id())) throw new IllegalArgumentException("중복 거래");
            var state = State.valueOf(f[4]);
            if (state != PAID && state != REJECTED) {
                throw new IllegalArgumentException("미확정 결과");
            }
            total = Math.addExact(total, payment.amount());
            rows.add(new Item(payment, state));
        }
        if (total != Long.parseLong(header[2])) {
            throw new IllegalArgumentException("요청 총액 불일치");
        }
        return new Receipt(header[0], rows, false);
    }
}
