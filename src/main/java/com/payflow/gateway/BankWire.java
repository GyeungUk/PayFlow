package com.payflow.gateway;

import com.payflow.bank.Payment;

import java.net.URLEncoder;

import static java.nio.charset.StandardCharsets.UTF_8;

/** 실습용 메시지 두 종류. 실제 은행 규격과 무관하다. */
public enum BankWire {
    FORM("application/x-www-form-urlencoded") {
        @Override
        public String encode(Payment p) {
            return "ref=" + escape(p.id()) + "&from=" + escape(p.from())
                    + "&to=" + escape(p.to()) + "&won=" + p.amount();
        }
    },
    TAB("text/plain") {
        @Override
        public String encode(Payment p) {
            return String.join("\t", exact(p.id()), exact(p.to()), exact(p.from()),
                    Long.toString(p.amount()));
        }
    };

    private final String contentType;

    BankWire(String type) {
        contentType = type;
    }

    public String type() {
        return contentType;
    }

    public abstract String encode(Payment p);

    private static String escape(String field) {
        return URLEncoder.encode(field, UTF_8);
    }

    private static String exact(String field) {
        if (field.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("필드에 제어 문자가 있습니다.");
        }
        return field;
    }
}
