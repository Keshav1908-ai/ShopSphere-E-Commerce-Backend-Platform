package com.shopsphere.util;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Human-readable, non-sequential order numbers, e.g. {@code ORD-20261215-7KQ2M9XA}.
 * 32^8 (~1.1e12) combinations per day make collisions practically impossible, and the unique
 * constraint on orders.order_number guarantees correctness regardless.
 */
@Component
public class OrderNumberGenerator {

    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final Clock clock;

    public OrderNumberGenerator(Clock clock) {
        this.clock = clock;
    }

    public String next() {
        return "ORD-" + LocalDate.now(clock).format(DATE) + "-" + SecureTokens.randomCode(8);
    }
}
