package com.payflow.office;

import com.payflow.bank.Payment;
import com.payflow.office.AwardRegistry.Award;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

public final class RecipientCheck {
    public enum Finding { MATCH, MISMATCH, UNKNOWN }
    public interface Directory {
        Optional<String> holderId(String account) throws TimeoutException;
    }

    public record Review(Award award, Finding finding) {}

    public static List<Review> inspect(List<Award> rows, Directory directory) {
        return rows.stream().map(row -> {
            try {
                var holder = directory.holderId(row.payment().to());
                boolean matches = holder.filter(row.student()::equals).isPresent();
                return new Review(row, matches ? Finding.MATCH : Finding.MISMATCH);
            } catch (TimeoutException e) {
                return new Review(row, Finding.UNKNOWN);
            }
        }).toList();
    }

    public static List<Payment> eligible(List<Review> results) {
        return results.stream().filter(row -> row.finding() == Finding.MATCH)
                .map(row -> row.award().payment()).toList();
    }
}
