package cc.ivera.alop.framework.saga;

/** Persisted progression of a single saga step. */
public enum SagaStepStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    RETRY_WAIT,
    UNKNOWN,
    FAILED,
    COMPENSATED;

    /** Step outcome is final and must never be executed again in the forward direction. */
    public boolean isSettled() {
        return this == SUCCEEDED || this == COMPENSATED;
    }

    /**
     * Only {@code UNKNOWN} steps are excluded: the domain rule forbids blind retries of outcomes we
     * cannot observe, so they stay parked for manual resolution.
     */
    public boolean canSafelyRetry() {
        return this != UNKNOWN;
    }
}
