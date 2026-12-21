package com.company.alop.framework.common.id;

/** Process-local Snowflake identifiers: 41-bit time, 10-bit worker, 12-bit sequence. */
public final class SnowflakeIdGenerator {
    private static final long EPOCH_MILLIS = 1_700_000_000_000L;
    private static final long MAX_WORKER_ID = 1023L;
    private static final long SEQUENCE_MASK = 4095L;

    private final long workerId;
    private long lastTimestamp = -1L;
    private long sequence;

    public SnowflakeIdGenerator(long workerId) {
        if (workerId < 0 || workerId > MAX_WORKER_ID) {
            throw new IllegalArgumentException("Worker ID must be between 0 and 1023");
        }
        this.workerId = workerId;
    }

    public synchronized long nextId() {
        long timestamp = System.currentTimeMillis();
        if (timestamp < lastTimestamp) {
            throw new IllegalStateException("System clock moved backwards");
        }
        if (timestamp == lastTimestamp) {
            sequence = (sequence + 1) & SEQUENCE_MASK;
            if (sequence == 0) {
                timestamp = nextMillis(lastTimestamp);
            }
        } else {
            sequence = 0;
        }
        lastTimestamp = timestamp;
        long id = ((timestamp - EPOCH_MILLIS) << 22) | (workerId << 12) | sequence;
        if (id <= 0) {
            throw new IllegalStateException("Generated identifier is not positive");
        }
        return id;
    }

    private static long nextMillis(long last) {
        long timestamp = System.currentTimeMillis();
        while (timestamp <= last) {
            timestamp = System.currentTimeMillis();
        }
        return timestamp;
    }
}
