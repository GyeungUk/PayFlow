package com.payflow.closing;

import com.payflow.bank.JdbcBank;
import com.payflow.bank.Payment;
import com.payflow.bank.Result;
import com.payflow.recovery.DurableBatch;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static com.payflow.recovery.BatchReport.State.PAID;
import static org.junit.jupiter.api.Assertions.*;

class Lesson40Test {
    private static String url() {
        return "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    }

    @Test
    void 지급_번호로_추적해도_출력에_계좌는_남기지_않는다() throws Exception {
        var bank = new JdbcBank(url());
        bank.open("SCHOOL", 100_000);
        bank.open("STUDENT", 20_000);
        var service = new DurableBatch(url(), bank);
        var payment = new Payment("P500", "SCHOOL", "STUDENT", 100_000);
        service.register("B", List.of(payment));
        var local = service.resume("B");

        var missing = PaymentTrace.inspect(local, "P500", bank, List.of());
        assertEquals(Reconciliation.Kind.LOCAL_ONLY, missing.difference().orElseThrow());
        var file = new BankFileInbox(url()).receive("F1,1,100000\nP500,SCHOOL,STUDENT,100000,PAID");
        var trace = PaymentTrace.inspect(local, "P500", bank, file.rows());
        assertEquals(PAID, trace.accepted());
        assertEquals(Result.PAID, trace.bankResponse().orElseThrow());
        assertEquals(1, trace.ledgerEntries());
        assertTrue(trace.difference().isEmpty());
        assertFalse(trace.toString().contains("SCHOOL"));
        assertFalse(trace.toString().contains("STUDENT"));
        assertEquals(120_000, bank.balance("STUDENT"));
        assertThrows(IllegalArgumentException.class,
                () -> PaymentTrace.inspect(local, "P999", bank, file.rows()));
    }
}
