package com.company.alop.framework.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micrometer.tracing.Link;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.exporter.FinishedSpan;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class AlopZipkinTracingTest {

  @Test
  void parsesFormatsAndInjectsW3cTraceparentIntoJdkHttpRequests() {
    String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
    String spanId = "00f067aa0ba902b7";
    String tp = TraceHeaderPropagator.formatTraceparent(traceId, spanId, true).orElseThrow();
    assertEquals("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01", tp);

    TraceHeaderPropagator.ParsedTrace parsed = TraceHeaderPropagator.parseTraceparent(tp).orElseThrow();
    assertEquals(traceId, parsed.traceId());
    assertEquals(spanId, parsed.spanId());
    assertTrue(parsed.sampled());

    assertEquals(Optional.empty(),
        TraceHeaderPropagator.parseTraceparent("00-00000000000000000000000000000000-00f067aa0ba902b7-01"));
    assertEquals(Optional.empty(), TraceHeaderPropagator.parseTraceparent("invalid"));

    MDC.put("traceId", traceId);
    MDC.put("spanId", spanId);
    try {
      HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://alop-asset:48105/internal/asset/v1/reservations/verify"));
      TraceHeaderPropagator.injectCurrentTrace(builder);
      HttpRequest req = builder.build();
      assertEquals(tp, req.headers().firstValue(TraceHeaderPropagator.HEADER_TRACEPARENT).orElse(""));
      assertEquals(traceId, req.headers().firstValue(CorrelationHeaders.TRACE_ID).orElse(""));
      assertEquals(spanId, req.headers().firstValue(CorrelationHeaders.SPAN_ID).orElse(""));
    } finally {
      MDC.remove("traceId");
      MDC.remove("spanId");
    }
  }

  @Test
  void tracingDefaultsAreLowestPrecedenceAndRespectOverrides() {
    StandardEnvironment env = new StandardEnvironment();
    env.getPropertySources().addFirst(new MapPropertySource("testOverride", Map.of(
        "ALOP_ZIPKIN_ENABLED", "true",
        "ALOP_ZIPKIN_ENDPOINT", "http://zipkin:9411/api/v2/spans",
        "ALOP_TRACING_SAMPLING_PROBABILITY", "0.25")));

    new AlopTracingDefaultsEnvironmentPostProcessor().postProcessEnvironment(env, new SpringApplication());

    assertEquals("true", env.getProperty("management.tracing.enabled"));
    assertEquals("0.25", env.getProperty("management.tracing.sampling.probability"));
    assertEquals("true", env.getProperty("management.zipkin.tracing.export.enabled"));
    assertEquals("http://zipkin:9411/api/v2/spans", env.getProperty("management.zipkin.tracing.endpoint"));
    assertEquals("auto", env.getProperty("spring.reactor.context-propagation"));
  }

  @Test
  void predicateFiltersActuatorProbeSpansAndKeepsBusinessSpans() {
    AlopZipkinTracingAutoConfiguration cfg = new AlopZipkinTracingAutoConfiguration();
    var predicate = cfg.alopProbeSpanExportingPredicate();

    assertFalse(predicate.isExportable(stubSpan("http get /actuator/health", Map.of("uri", "/actuator/health"))));
    assertFalse(predicate.isExportable(stubSpan("http get", Map.of("http.url", "http://localhost:48090/actuator/prometheus"))));
    assertTrue(predicate.isExportable(stubSpan("http post /api/admin/v1/assets", Map.of("uri", "/api/admin/v1/assets"))));
    assertTrue(predicate.isExportable(stubSpan("http post /internal/tenant/v1/directory/batch-query", Map.of("uri", "/internal/tenant/v1/directory/batch-query"))));
  }

  private static FinishedSpan stubSpan(String name, Map<String, String> tags) {
    return new FinishedSpan() {
      @Override public FinishedSpan setName(String n) { return this; }
      @Override public String getName() { return name; }
      @Override public Instant getStartTimestamp() { return Instant.EPOCH; }
      @Override public Instant getEndTimestamp() { return Instant.EPOCH; }
      @Override public FinishedSpan setTags(Map<String, String> t) { return this; }
      @Override public Map<String, String> getTags() { return tags; }
      @Override public FinishedSpan setEvents(Collection<Map.Entry<Long, String>> e) { return this; }
      @Override public Collection<Map.Entry<Long, String>> getEvents() { return List.of(); }
      @Override public String getSpanId() { return "00f067aa0ba902b7"; }
      @Override public String getParentId() { return null; }
      @Override public String getRemoteIp() { return null; }
      @Override public FinishedSpan setLocalIp(String ip) { return this; }
      @Override public int getRemotePort() { return 0; }
      @Override public FinishedSpan setRemotePort(int port) { return this; }
      @Override public String getTraceId() { return "4bf92f3577b34da6a3ce929d0e0e4736"; }
      @Override public Throwable getError() { return null; }
      @Override public FinishedSpan setError(Throwable error) { return this; }
      @Override public Span.Kind getKind() { return Span.Kind.SERVER; }
      @Override public String getRemoteServiceName() { return null; }
      @Override public FinishedSpan setRemoteServiceName(String remoteServiceName) { return this; }
      @Override public List<Link> getLinks() { return List.of(); }
    };
  }
}
