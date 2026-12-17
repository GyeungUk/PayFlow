package com.payflow.bank;

public record Payment(String id, String from, String to, long amount) {
    public Payment {
        checkId(id);
        checkId(from);
        checkId(to);
        if (from.equals(to)) {
            throw new IllegalArgumentException("서로 다른 계좌를 지정하세요.");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("지급액은 0원보다 커야 합니다.");
        }
    }

    static void checkId(String id) {
        if (id == null || id.isBlank() || id.length() > 128) {
            throw new IllegalArgumentException("ID는 공백이 아닌 1~128자여야 합니다.");
        }
    }
}
