package com.payflow.operations;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Lesson42Test {
    @Test void 계좌가_하나거나_넷이어도_총액이_일치한다() throws Exception {
        for (int workers : new int[]{1, 4}) {
            for (int schools : new int[]{1, 4}) {
                var trial = PaymentLoad.run(4_000, workers, schools);
                assertEquals(4_000, trial.samples().size());
                assertEquals(4_000, trial.posted());
                assertEquals(0, trial.available());
                System.out.println(trial.summary());
            }
        }
    }

    @Test void 정확히_배분되지_않으면_시작하지_않는다() {
        assertThrows(IllegalArgumentException.class, () -> PaymentLoad.run(7, 4, 2));
    }
}
