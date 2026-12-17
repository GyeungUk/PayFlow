package com.payflow.office;

import com.payflow.bank.Payment;
import java.util.UUID;

final class OfficeFixture {
    static String url() {
        return "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    }

    static Payment pay(String id, String recipient) {
        return new Payment(id, "SCHOOL", recipient, 100_000);
    }
}
