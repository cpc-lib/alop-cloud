package com.company.alop.framework.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ObservabilityStarterTest {

    @Test
    void correlationHeadersGenerateValidIdsAndNormalizeValues() {
        assertEquals("X-Trace-Id", CorrelationHeaders.TRACE_ID);
        assertEquals("X-Span-Id", CorrelationHeaders.SPAN_ID);
        assertEquals("X-Parent-Span-Id", CorrelationHeaders.PARENT_SPAN_ID);
        assertEquals("X-Request-Id", CorrelationHeaders.REQUEST_ID);
        assertEquals("X-Correlation-Id", CorrelationHeaders.CORRELATION_ID);
        assertEquals("X-Tenant-Id", CorrelationHeaders.TENANT_ID);

        String trace1 = CorrelationHeaders.generateTraceId();
        String trace2 = CorrelationHeaders.generateTraceId();
        assertTrue(trace1.matches("[0-9a-f]{32}"));
        assertNotEquals(trace1, trace2);

        String span = CorrelationHeaders.generateSpanId();
        assertTrue(span.matches("[0-9a-f]{16}"));

        assertEquals("", CorrelationHeaders.normalizeHeaderValue(null));
        assertEquals("abc", CorrelationHeaders.normalizeHeaderValue("  abc  "));
    }

    @Test
    void metricNamesAreDistinctAndPrefixed() {
        List<String> names = List.of(
                MetricNames.HTTP_REQUESTS_TOTAL,
                MetricNames.HTTP_REQUEST_DURATION,
                MetricNames.OUTBOX_PENDING_COUNT,
                MetricNames.OUTBOX_PUBLISHED_TOTAL,
                MetricNames.INBOX_DEDUP_HITS_TOTAL,
                MetricNames.IDEMPOTENCY_CONFLICTS_TOTAL,
                MetricNames.JOB_EXECUTIONS_TOTAL,
                MetricNames.JOB_OVERLAP_SKIPPED_TOTAL,
                MetricNames.LOCK_ACQUIRES_TOTAL,
                MetricNames.INTEGRATION_UNKNOWN_TOTAL,
                MetricNames.PAYMENT_CALLBACK_REJECTED_TOTAL,
                MetricNames.NOTIFICATION_CALLBACK_REJECTED_TOTAL
        );
        assertEquals(names.size(), Set.copyOf(names).size());
        for (String name : names) {
            assertTrue(name.startsWith("alop."), () -> "Unexpected prefix: " + name);
        }
    }

    @Test
    void traceContextCreatesRootAndChildSpansAndValidatesTenant() {
        TraceContext root = TraceContext.newRoot(15L);
        assertEquals("", root.parentSpanId());
        assertEquals(root.traceId(), root.correlationId());
        assertEquals(15L, root.tenantId());

        TraceContext child = root.childSpan();
        assertEquals(root.traceId(), child.traceId());
        assertEquals(root.spanId(), child.parentSpanId());
        assertNotEquals(root.spanId(), child.spanId());
        assertEquals(root.tenantId(), child.tenantId());
        assertEquals(root.correlationId(), child.correlationId());

        TraceContext anonymous = TraceContext.newRoot(null);
        assertNull(anonymous.tenantId());

        TraceContext custom = new TraceContext(" t-1 ", " s-1 ", null, 1L, " ");
        assertEquals("t-1", custom.traceId());
        assertEquals("s-1", custom.spanId());
        assertEquals("", custom.parentSpanId());
        assertEquals("t-1", custom.correlationId());

        assertThrows(IllegalArgumentException.class, () -> new TraceContext(" ", "s", "", 1L, "c"));
        assertThrows(IllegalArgumentException.class, () -> new TraceContext("t", "", "", 1L, "c"));
        assertThrows(IllegalArgumentException.class, () -> new TraceContext("t", "s", "", 0L, "c"));
        assertThrows(IllegalArgumentException.class, () -> new TraceContext("t", "s", "", -5L, "c"));
    }

    @Test
    void healthCheckSnapshotFactoriesProtectDetailsImmutability() {
        Instant now = Instant.parse("2026-12-23T05:00:00Z");
        Map<String, String> details = new HashMap<>();
        details.put("db", "ok");

        HealthCheckSnapshot up = HealthCheckSnapshot.up(" alop-billing ", now, details);
        details.put("redis", "mutated");

        assertEquals("alop-billing", up.serviceName());
        assertEquals(HealthCheckSnapshot.Status.UP, up.status());
        assertEquals(Map.of("db", "ok"), up.details());
        assertThrows(UnsupportedOperationException.class, () -> up.details().put("x", "y"));

        assertEquals(HealthCheckSnapshot.Status.DEGRADED, HealthCheckSnapshot.degraded("svc", now, null).status());
        assertEquals(Map.of(), HealthCheckSnapshot.down("svc", now, null).details());

        assertThrows(IllegalArgumentException.class, () -> HealthCheckSnapshot.up(" ", now, null));
        assertThrows(NullPointerException.class, () -> new HealthCheckSnapshot("svc", null, now, null));
        assertThrows(NullPointerException.class, () -> new HealthCheckSnapshot("svc", HealthCheckSnapshot.Status.UP, null, null));
    }
}
