package com.payflow.closing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import static com.payflow.closing.AuditTrail.Action.*;
import static com.payflow.closing.AuditTrail.Reason.*;
import static com.payflow.closing.AuditTrail.Event;
import static org.junit.jupiter.api.Assertions.*;

class Lesson38Test {
    @Test
    void 늦게_기록된_결재와_같은_시각의_두_조치를_복원한다(@TempDir Path dir) throws Exception {
        String url = "jdbc:h2:file:" + dir.resolve("events");
        var trail = new AuditTrail(url);
        Instant t = Instant.parse("2026-12-16T02:00:00Z");
        var approval = new Event("S", "P500", "U1", t, APPROVE, APPROVAL_GRANTED);
        var lookup = new Event("S", "P500", "U2", t.plusSeconds(60), LOOKUP, LOST_RESPONSE);
        var retry = new Event("S", "P500", "U2", t.plusSeconds(60), RETRY, NO_RECORD);
        var fix = new Event("S", "P500", "U3", t.plusSeconds(90), CORRECT, BANK_CONFIRMED);
        trail.append(lookup);
        trail.append(retry);
        trail.append(approval);
        trail.append(fix);
        trail.append(new Event("B", "P500", "U4", t, APPROVE, APPROVAL_GRANTED));

        var history = new AuditTrail(url).read("S", "P500");
        assertEquals(List.of(approval, lookup, retry, fix), history);
        assertEquals(NO_RECORD, history.get(2).reason());
        assertThrows(IllegalArgumentException.class,
                () -> trail.append(new Event("S", "P500", " ", t, RETRY, NO_RECORD)));
    }
}
