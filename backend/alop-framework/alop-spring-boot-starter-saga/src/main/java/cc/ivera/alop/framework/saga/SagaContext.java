package cc.ivera.alop.framework.saga;

/** Execution context handed to step and compensation handlers. */
public record SagaContext(
    long tenantId,
    String sagaType,
    String sagaKey,
    String payloadJson,
    String stepName,
    int attempt) {
}
