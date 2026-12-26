package cc.ivera.alop.tenant.application.saga;

/** Progression states for durable tenant orchestration sagas. */
public enum TenantSagaStepStatus {
    PENDING,
    COMPLETED,
    FAILED,
    COMPENSATED
}
