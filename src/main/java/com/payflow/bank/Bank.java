package com.payflow.bank;

import java.util.Optional;
import java.util.concurrent.TimeoutException;

public interface Bank {
    Result send(Payment payment) throws TimeoutException;

    Optional<Result> lookup(Payment payment) throws TimeoutException;
}
