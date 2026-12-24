package com.company.alop.framework.observability;

/**
 * Immutable distributed tracing context propagated across requests, jobs, and events.
 */
public record TraceContext(
        String traceId,
        String spanId,
        String parentSpanId,
        Long tenantId,
        String correlationId
) {

    public TraceContext {
        if (traceId == null || traceId.isBlank()) {
            throw new IllegalArgumentException("traceId must not be blank");
        }
        if (spanId == null || spanId.isBlank()) {
            throw new IllegalArgumentException("spanId must not be blank");
        }
        if (tenantId != null && tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive when provided");
        }
        traceId = traceId.trim();
        spanId = spanId.trim();
        parentSpanId = parentSpanId == null ? "" : parentSpanId.trim();
        correlationId = (correlationId == null || correlationId.isBlank()) ? traceId : correlationId.trim();
    }

    public static TraceContext newRoot(Long tenantId) {
        String traceId = CorrelationHeaders.generateTraceId();
        return new TraceContext(traceId, CorrelationHeaders.generateSpanId(), "", tenantId, traceId);
    }

    public TraceContext childSpan() {
        return new TraceContext(traceId, CorrelationHeaders.generateSpanId(), spanId, tenantId, correlationId);
    }
}
