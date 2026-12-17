package com.payflow.closing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class Lesson31Test {
    private static final String HEAD = "DAY-1,2,200000\n";
    private static final String A = "P1,S,A,100000,PAID\n";
    private static final String B = "P2,S,B,100000,REJECTED\n";

    @Test
    void 일부만_도착하면_접수를_보류하고_완전한_파일을_기억한다(@TempDir Path dir) throws Exception {
        String url = "jdbc:h2:file:" + dir.resolve("files");
        var inbox = new BankFileInbox(url);
        assertThrows(IllegalArgumentException.class, () -> inbox.receive(HEAD + A));
        assertThrows(IllegalArgumentException.class, () -> inbox.read("DAY-1"));

        var first = inbox.receive(HEAD + A + B);
        assertFalse(first.replay());
        var restarted = new BankFileInbox(url);
        assertTrue(restarted.receive(HEAD + A + B).replay());
        assertThrows(IllegalArgumentException.class,
                () -> restarted.receive(HEAD + A + B.replace("REJECTED", "PAID")));
        assertEquals(first.rows(), restarted.read("DAY-1"));
    }

    @Test
    void 파일_식별자와_금액과_거래번호를_각각_검사한다() throws Exception {
        var inbox = new BankFileInbox("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        for (var bad : new String[]{"", ",2,200000\n" + A + B, HEAD + A + A,
                "DAY-1,2,199999\n" + A + B, HEAD + A + B.replace("REJECTED", "READY")}) {
            assertThrows(IllegalArgumentException.class, () -> inbox.receive(bad));
        }
        assertEquals(2, inbox.receive(HEAD + A + B).rows().size());
    }
}
