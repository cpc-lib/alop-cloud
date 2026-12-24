package com.company.alop.framework.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class LogMaskingAndTraceContextHolderTest {

  @Test
  void masksPiiTokensAndCallbackSignatures() {
    String raw = "Authorization: Bearer eyJhbGciOi.abc.def phone=13812345678 "
        + "email=alice.smith@example.com id=310101199001011234 "
        + "X-Callback-Signature: sig_abcdef123456 password=superSecretValue";
    String masked = LogMaskingUtil.mask(raw);

    assertFalse(masked.contains("eyJhbGciOi.abc.def"));
    assertFalse(masked.contains("13812345678"));
    assertFalse(masked.contains("alice.smith@example.com"));
    assertFalse(masked.contains("310101199001011234"));
    assertFalse(masked.contains("sig_abcdef123456"));
    assertFalse(masked.contains("superSecretValue"));

    assertTrue(masked.contains("138****5678"));
    assertTrue(masked.contains("a***@example.com"));
    assertTrue(masked.contains("3101**********1234"));
    assertTrue(masked.contains("Bearer ***"));
  }

  @Test
  void formatsEscapedSingleLineJsonWithMasking() {
    TraceContext ctx = new TraceContext("trace-123", "span-456", "", 1001L, "trace-123");
    String line = JsonLogFormatter.format(
        Instant.parse("2026-12-23T08:00:00Z"),
        "INFO",
        "alop-billing",
        "prod",
        ctx,
        "vt-1",
        "BillingService",
        "Bill \"B-1\" sent to 13900001111\nnext");

    assertFalse(line.contains("\n"));
    assertTrue(line.startsWith("{") && line.endsWith("}"));
    assertTrue(line.contains("\"traceId\":\"trace-123\""));
    assertTrue(line.contains("\"spanId\":\"span-456\""));
    assertTrue(line.contains("\"tenantId\":1001"));
    assertTrue(line.contains("\\\"B-1\\\""));
    assertTrue(line.contains("139****1111"));
    assertFalse(line.contains("13900001111"));
  }

  @Test
  void traceContextHolderRestoresAndIsolatesAcrossVirtualThreads() throws Exception {
    TraceContext outer = TraceContext.newRoot(1001L);
    TraceContext inner = outer.childSpan();

    assertTrue(TraceContextHolder.current().isEmpty());
    TraceContextHolder.runWith(outer, () -> {
      assertEquals(outer.spanId(), TraceContextHolder.current().orElseThrow().spanId());
      TraceContextHolder.runWith(inner, () ->
          assertEquals(inner.spanId(), TraceContextHolder.current().orElseThrow().spanId()));
      assertEquals(outer.spanId(), TraceContextHolder.current().orElseThrow().spanId());
    });
    assertTrue(TraceContextHolder.current().isEmpty());

    try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
      String observed = exec.submit(() ->
          TraceContextHolder.callWith(outer, () -> TraceContextHolder.current().orElseThrow().traceId())).get();
      assertEquals(outer.traceId(), observed);
    }
    assertTrue(TraceContextHolder.current().isEmpty());
  }
}
