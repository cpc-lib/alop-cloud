package com.company.alop.framework.test.support;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Deterministic monotonic {@link LongSupplier} ID generator for tests.
 */
public final class TestIdGenerator implements LongSupplier {

    private static final long DEFAULT_START = 1_000_000L;

    private final AtomicLong sequence;

    private TestIdGenerator(long start) {
        if (start <= 0) {
            throw new IllegalArgumentException("start must be positive");
        }
        this.sequence = new AtomicLong(start);
    }

    public static TestIdGenerator defaultSequence() {
        return new TestIdGenerator(DEFAULT_START);
    }

    public static TestIdGenerator startingAt(long start) {
        return new TestIdGenerator(start);
    }

    @Override
    public long getAsLong() {
        return sequence.getAndIncrement();
    }

    public long peek() {
        return sequence.get();
    }

    public void reset(long nextValue) {
        if (nextValue <= 0) {
            throw new IllegalArgumentException("nextValue must be positive");
        }
        sequence.set(nextValue);
    }
}
