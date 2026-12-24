package com.company.alop.framework.test.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fixed and advanceable UTC {@link Clock} for deterministic unit and integration tests.
 */
public final class TestClockSupport extends Clock {

    private final AtomicReference<Instant> current;
    private final ZoneId zone;

    private TestClockSupport(Instant initial, ZoneId zone) {
        this.current = new AtomicReference<>(Objects.requireNonNull(initial, "initial must not be null"));
        this.zone = Objects.requireNonNull(zone, "zone must not be null");
    }

    public static TestClockSupport fixed(Instant instant) {
        return new TestClockSupport(instant, ZoneOffset.UTC);
    }

    public static TestClockSupport nowUtc() {
        return new TestClockSupport(Instant.now(), ZoneOffset.UTC);
    }

    public Instant advance(Duration duration) {
        Objects.requireNonNull(duration, "duration must not be null");
        return current.updateAndGet(now -> now.plus(duration));
    }

    public void setInstant(Instant instant) {
        current.set(Objects.requireNonNull(instant, "instant must not be null"));
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId newZone) {
        Objects.requireNonNull(newZone, "newZone must not be null");
        if (zone.equals(newZone)) {
            return this;
        }
        return new TestClockSupport(current.get(), newZone);
    }

    @Override
    public Instant instant() {
        return current.get();
    }
}
