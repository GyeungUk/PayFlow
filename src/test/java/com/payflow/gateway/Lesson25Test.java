package com.payflow.gateway;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class Lesson25Test {
    @Test
    void 명단을_분할하면_페이지_조회가_줄어든다() {
        var queue = new DispatchQueue("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var ids = IntStream.range(0, 64).mapToObj(i -> "P-" + i).toList();
        queue.enqueue(ids);
        int before = 0;
        int after = 0;
        var seen = new HashSet<String>();
        for (int worker = 0; worker < 4; worker++) {
            var full = queue.scan(worker, 4, 8, false);
            var split = queue.scan(worker, 4, 8, true);
            assertEquals(full.ids(), split.ids());
            for (String id : split.ids()) assertTrue(seen.add(id));
            before += full.statements();
            after += split.statements();
        }
        assertEquals(new HashSet<>(ids), seen);
        assertEquals(36, before);
        assertEquals(12, after);
    }
}
