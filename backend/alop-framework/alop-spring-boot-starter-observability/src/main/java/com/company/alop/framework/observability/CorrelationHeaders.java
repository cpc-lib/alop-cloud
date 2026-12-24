package com.company.alop.framework.observability;

import java.util.UUID;

/**
 * Canonical HTTP and messaging correlation header names for ALOP Cloud observability.
 */
public final class CorrelationHeaders {

    public static final String TRACE_ID = "X-Trace-Id";
    public static final String SPAN_ID = "X-Span-Id";
    public static final String PARENT_SPAN_ID = "X-Parent-Span-Id";
    public static final String REQUEST_ID = "X-Request-Id";
    public static final String CORRELATION_ID = "X-Correlation-Id";
    public static final String TENANT_ID = "X-Tenant-Id";

    private CorrelationHeaders() {
    }

    public static String generateTraceId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public static String generateSpanId() {
        return generateTraceId().substring(0, 16);
    }

    public static String normalizeHeaderValue(String value) {
        return value == null ? "" : value.trim();
    }
}
