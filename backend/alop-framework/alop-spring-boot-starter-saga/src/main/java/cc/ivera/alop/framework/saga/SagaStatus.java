package cc.ivera.alop.framework.saga;

/**
 * Lifecycle of a durable saga instance.
 *
 * <p>{@code MANUAL_INTERVENTION} is the only terminal state that requires human action: it is
 * entered when a step reports {@link SagaStepStatus#UNKNOWN}, when retries are exhausted, or when a
 * compensation fails. Such sagas are never re-driven automatically.
 */
public enum SagaStatus {
    RUNNING,
    RETRY_WAIT,
    COMPLETED,
    COMPENSATING,
    COMPENSATED,
    MANUAL_INTERVENTION;

    public boolean isTerminal() {
        return this == COMPLETED || this == COMPENSATED || this == MANUAL_INTERVENTION;
    }

    public boolean isAutoDrivable() {
        return this == RUNNING || this == RETRY_WAIT || this == COMPENSATING;
    }
}
