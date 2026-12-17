package com.payflow.closing;

import com.payflow.bank.Payment;
import com.payflow.recovery.BatchReport.Item;
import org.junit.jupiter.api.Test;
import java.net.http.*;
import java.util.*;
import static com.payflow.recovery.BatchReport.State.*;
import static org.junit.jupiter.api.Assertions.*;

class Lesson37Test {
    @Test
    void 학교와_공개_필드를_조회와_다운로드에_동일하게_적용한다() throws Exception {
        String session = "Bearer " + UUID.randomUUID();
        var rows = List.of(
                new SchoolHistory.Record("A", "가상학생", new Item(
                        new Payment("P1", "school-A", "account-A", 100), PAID)),
                new SchoolHistory.Record("B", "예시학생", new Item(
                        new Payment("P2", "school-B", "account-B", 200), CHECKING)));
        try (var server = new SchoolHistory(Map.of(session, "A"), rows);
             var client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build()) {
            var body = HttpResponse.BodyHandlers.ofString();
            for (String path : List.of("/history/", "/download/")) {
                var denied = HttpRequest.newBuilder(server.uri().resolve(path + "B"))
                        .header("Authorization", session).build();
                var response = client.send(denied, body);
                assertEquals(403, response.statusCode());
                assertTrue(response.body().isEmpty());

                var own = HttpRequest.newBuilder(server.uri().resolve(path + "A"));
                assertEquals(401, client.send(own.build(), body).statusCode());
                var result = client.send(own.header("Authorization", session).build(), body);
                assertEquals(200, result.statusCode());
                if (path.equals("/history/")) {
                    assertEquals("[{\"won\":100,\"state\":\"PAID\"}]", result.body());
                } else {
                    assertTrue(result.headers().firstValue("Content-Disposition").isPresent());
                    assertEquals("won,state\r\n100,PAID\r\n", result.body());
                }
            }
        }
    }
}
