package com.payflow.gateway;

public enum BankReply {
    PAID, DECLINED, PENDING, AUTH_REFUSED, UNKNOWN;

    public static BankReply decode(int http, String body, String expectedId) {
        // 이 모의 계약에서는 인증 거절이 입금 처리보다 앞선다.
        if (http == 401) return AUTH_REFUSED;
        if (http != 200) return UNKNOWN;
        String[] parts = body.split(":", 2);
        if (parts.length != 2 || !expectedId.equals(parts[1])) return UNKNOWN;
        return switch (parts[0]) {
            case "00" -> PAID;
            case "41" -> DECLINED;
            case "09" -> PENDING;
            default -> UNKNOWN;
        };
    }
}
