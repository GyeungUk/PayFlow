package com.payflow.operations;

import org.junit.jupiter.api.Test;
import java.util.stream.LongStream;
import static org.junit.jupiter.api.Assertions.*;

class Lesson41Test {
    @Test void 규모가_달라도_각각_한번씩_출금한다() throws Exception {
        for (int count : new int[]{1_000, 10_000}) {
            var trial = PaymentLoad.run(count, 4, 1);
            assertEquals(count, trial.posted());
            assertEquals(0, trial.available());
            assertEquals(count, trial.samples().size());
            assertEquals(95, trial.p95(LongStream.rangeClosed(1, 100)));
            assertTrue(trial.samples().stream().allMatch(s ->
                    s.connection() + s.lockedRead() <= s.elapsed()));
            System.out.println(trial.summary());
        }
    }
}
