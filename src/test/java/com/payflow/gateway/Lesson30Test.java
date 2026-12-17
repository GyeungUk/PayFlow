package com.payflow.gateway;

import com.payflow.bank.JdbcBank;
import com.payflow.recovery.DurableBatch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class Lesson30Test {
    @Test
    void 강제_종료_뒤_자동_확정과_조사_대상을_구분한다(@TempDir Path dir) throws Exception {
        String url = "jdbc:h2:file:" + dir.resolve("demo");
        String cp = String.join(File.pathSeparator, location(GatewayWorker.class),
                location(DurableBatch.class), location(org.h2.Driver.class));
        var java = Path.of(System.getProperty("java.home"), "bin", "java");
        var child = new ProcessBuilder(java.toString(), "-cp", cp,
                GatewayWorker.class.getName(), url).inheritIO().start();
        try {
            assertTrue(child.waitFor(30, TimeUnit.SECONDS));
            assertEquals(74, child.exitValue());
        } finally {
            if (child.isAlive()) child.destroyForcibly();
        }
        var bank = new JdbcBank(url + ";IFEXISTS=TRUE");
        var batch = new DurableBatch(url, bank);
        assertEquals(3, batch.inspect("B").checking());
        var summary = RecoverySummary.recover("B", batch);
        assertEquals(2, summary.paid());
        assertEquals(1, summary.rejected());
        assertEquals(List.of("LOST"), summary.review());
        assertEquals(summary, RecoverySummary.recover("B", batch));
        assertEquals(200_000, bank.balance("school"));
        assertEquals(100_000, bank.balance("a"));
        assertEquals(0, bank.balance("b"));
        assertEquals(100_000, bank.balance("c"));
        assertEquals(1, bank.entries("NEXT"));
        assertEquals(1, bank.entries("DELAY"));
        assertEquals(0, bank.entries("LOST"));
    }

    private static String location(Class<?> type) throws Exception {
        var path = type.getProtectionDomain().getCodeSource().getLocation();
        return Path.of(path.toURI()).toString();
    }
}
