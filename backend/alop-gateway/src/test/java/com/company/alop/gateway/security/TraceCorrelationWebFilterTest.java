package com.company.alop.gateway.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class TraceCorrelationWebFilterTest {

  @Test
  void generatesTraceAndSpanIdsWhenMissingAndClearsMdc() {
    TraceCorrelationWebFilter filter = new TraceCorrelationWebFilter();
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/admin/v1/assets").build());

    AtomicReference<String> downstreamTrace = new AtomicReference<>();
    AtomicReference<String> downstreamSpan = new AtomicReference<>();

    filter.filter(exchange, mutated -> {
      downstreamTrace.set(mutated.getRequest().getHeaders().getFirst(TraceCorrelationWebFilter.HEADER_TRACE_ID));
      downstreamSpan.set(mutated.getRequest().getHeaders().getFirst(TraceCorrelationWebFilter.HEADER_SPAN_ID));
      assertEquals(downstreamTrace.get(), MDC.get("traceId"));
      assertEquals(downstreamSpan.get(), MDC.get("spanId"));
      assertEquals("GET", MDC.get("httpMethod"));
      assertEquals("/api/admin/v1/assets", MDC.get("httpPath"));
      return Mono.empty();
    }).block();

    assertNotNull(downstreamTrace.get());
    assertEquals(32, downstreamTrace.get().length());
    assertNotNull(downstreamSpan.get());
    assertEquals(16, downstreamSpan.get().length());
    assertEquals(downstreamTrace.get(),
        exchange.getResponse().getHeaders().getFirst(TraceCorrelationWebFilter.HEADER_TRACE_ID));
    assertNull(MDC.get("traceId"));
    assertNull(MDC.get("spanId"));
    assertNull(MDC.get("httpMethod"));
    assertNull(MDC.get("httpPath"));
    assertNull(MDC.get("httpStatus"));
    assertNull(MDC.get("durationMs"));
  }

  @Test
  void preservesValidIncomingTraceIdAndSanitizesUnsafeHeader() {
    TraceCorrelationWebFilter filter = new TraceCorrelationWebFilter();
    MockServerWebExchange valid = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/admin/v1/assets")
            .header(TraceCorrelationWebFilter.HEADER_TRACE_ID, "req-trace-abc123")
            .build());
    filter.filter(valid, mutated -> Mono.empty()).block();
    assertEquals("req-trace-abc123",
        valid.getResponse().getHeaders().getFirst(TraceCorrelationWebFilter.HEADER_TRACE_ID));

    String sanitized = TraceCorrelationWebFilter.normalizeTraceId("bad\r\nheader value");
    assertTrue(sanitized.matches("[A-Za-z0-9]{32}"));
  }

  @Test
  void recordsAndMasksQueryParametersAndClearsMdc() {
    TraceCorrelationWebFilter filter = new TraceCorrelationWebFilter();
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/admin/v1/assets?page=1&size=20&token=secret123&mobile=13812345678")
            .build());

    AtomicReference<String> capturedQuery = new AtomicReference<>();
    filter.filter(exchange, mutated -> {
      capturedQuery.set(MDC.get("httpQuery"));
      return Mono.empty();
    }).block();

    assertEquals("page=1&size=20&token=***&mobile=138****5678", capturedQuery.get());
    assertNull(MDC.get("httpQuery"));
  }

  @Test
  void propagatesW3cTraceparentDownstreamForZipkinTraceLinking() {
    TraceCorrelationWebFilter filter = new TraceCorrelationWebFilter();
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/admin/v1/assets").build());

    AtomicReference<String> downstreamTraceparent = new AtomicReference<>();
    AtomicReference<String> downstreamTraceId = new AtomicReference<>();
    AtomicReference<String> downstreamSpanId = new AtomicReference<>();
    filter.filter(exchange, mutated -> {
      downstreamTraceparent.set(mutated.getRequest().getHeaders().getFirst("traceparent"));
      downstreamTraceId.set(mutated.getRequest().getHeaders().getFirst(TraceCorrelationWebFilter.HEADER_TRACE_ID));
      downstreamSpanId.set(mutated.getRequest().getHeaders().getFirst(TraceCorrelationWebFilter.HEADER_SPAN_ID));
      return Mono.empty();
    }).block();

    assertEquals(
        "00-" + downstreamTraceId.get() + "-" + downstreamSpanId.get() + "-01",
        downstreamTraceparent.get());
  }
}
