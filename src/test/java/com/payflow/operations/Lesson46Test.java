package com.payflow.operations;

import com.payflow.bank.*;
import com.payflow.recovery.DurableBatch;
import org.h2.tools.Backup;
import org.h2.tools.Restore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson46Test {
    @Test void 오래된_백업을_새_경로에_복원하고_은행과_대조한다(@TempDir Path dir) throws Exception {
        var ledger = new JdbcBank("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        ledger.open("school", 100_000);
        ledger.open("student", 20_000);
        var rows = List.of(new Payment("P46", "school", "student", 100_000));
        var live = new DurableBatch("jdbc:h2:file:" + dir.resolve("pay"), ledger);
        live.register("B", rows);
        String zip = dir.resolve("before.zip").toString();
        Backup.execute(zip, dir.toString(), "pay", true);
        assertEquals(1, live.resume("B").paid());

        var target = Files.createDirectory(dir.resolve("recovered"));
        long started = System.nanoTime();
        Restore.execute(zip, target.toString(), "pay");
        var restored = new DurableBatch("jdbc:h2:file:" + target.resolve("pay") + ";IFEXISTS=TRUE", ledger);
        var snapshot = restored.inspect("B");
        long elapsed = System.nanoTime() - started;
        assertEquals(1, snapshot.ready());
        var issues = RestoreAudit.inspect(rows, snapshot, ledger);
        assertEquals(List.of(new RestoreAudit.Finding("P46", "READY → PAID")), issues);
        assertEquals(120_000, ledger.balance("student"));
        assertEquals(1, ledger.entries("P46"));
        System.out.printf("restore_us=%d differing_rows=%d%n", elapsed / 1000, issues.size());
    }
}
