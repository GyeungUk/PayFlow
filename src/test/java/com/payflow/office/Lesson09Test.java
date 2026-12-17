package com.payflow.office;

import com.payflow.office.AwardRegistry.Award;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import static com.payflow.office.RecipientCheck.*;
import static com.payflow.office.OfficeFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson09Test {
    @Test
    void 불일치_네_건과_미확인_세_건을_분리한다() {
        var rows = IntStream.rangeClosed(1, 10)
                .mapToObj(i -> new Award("S" + i, pay("P" + i, "A" + i))).toList();
        Directory directory = account -> {
            int n = Integer.parseInt(account.substring(1));
            if (n <= 3) throw new TimeoutException();
            if (n <= 7) return Optional.of("OTHER");
            return Optional.of("S" + n);
        };

        var reviews = inspect(rows, directory);
        assertEquals(3, reviews.stream().filter(r -> r.finding() == Finding.UNKNOWN).count());
        assertEquals(4, reviews.stream().filter(r -> r.finding() == Finding.MISMATCH).count());
        var ready = eligible(reviews);
        assertEquals(3, ready.size());
        assertEquals("P8", ready.getFirst().id());
        assertThrows(UnsupportedOperationException.class, ready::clear);
    }
}
