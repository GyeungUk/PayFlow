package com.payflow.office;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Lesson08Test {
    private static final String HEADER = "student\tid\taccount\tamount\n";

    @Test
    void 앞자리_유실은_추정하지_않는다() {
        String file = HEADER + "A\tP1\t001234\t100000\n"
                + "B\tP2\t1234\t100000\n";
        var review = RosterFile.check(file, "SCHOOL", 2, 200_000);
        assertEquals("001234", review.rows().getFirst().payment().to());
        assertEquals(100_000, review.total());
        assertEquals(new RosterFile.Issue(3, "계좌는 여섯 자리"), review.errors().getFirst());
        assertEquals(3, review.errors().size());
        assertThrows(IllegalStateException.class, review::verified);
    }

    @Test
    void 빈_금액과_합계_오류도_차단한다() {
        var empty = RosterFile.check(HEADER + "A\tP1\t001234\t", "SCHOOL", 1, 0);
        assertEquals("금액 형식 오류", empty.errors().getFirst().reason());
        String row = HEADER + "A\tP1\t001234\t100000";
        assertThrows(IllegalStateException.class, RosterFile.check(row, "SCHOOL", 1, 1)::verified);
        assertEquals(1, RosterFile.check(row, "SCHOOL", 1, 100_000).verified().size());
    }
}
