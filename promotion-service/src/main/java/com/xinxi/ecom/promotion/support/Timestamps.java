package com.xinxi.ecom.promotion.support;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Current time with the precision of a PostgreSQL {@code timestamptz} column, so that a timestamp
 * returned right after a write equals the one read back later.
 */
public final class Timestamps {

    private Timestamps() {
    }

    public static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }
}
