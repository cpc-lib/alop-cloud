package cc.ivera.alop.gateway.security;

import cc.ivera.alop.framework.observability.TraceHeaderPropagator;
import io.micrometer.observation.Observation;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.handler.TracingObservationHandler;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

/**
 * Reactive gateway correlation & HTTP access-logging filter that ensures every request
 * carries a valid {@code X-Trace-Id} and fresh {@code X-Span-Id} downstream (for ELK
 * correlation), echoes {@code X-Trace-Id} on the HTTP response, and logs the API endpoint,
 * HTTP status, and end-to-end latency in milliseconds.
 *
 * <p>Never trusts client-supplied {@code X-Tenant-Id} or {@code X-User-Id} headers.
 */
@Component
public class TraceCorrelationWebFilter implements WebFilter, Ordered {

  private static final Logger log = LoggerFactory.getLogger(TraceCorrelationWebFilter.class);

  public static final String HEADER_TRACE_ID = "X-Trace-Id";
  public static final String HEADER_SPAN_ID = "X-Span-Id";
  private static final int MAX_TRACE_ID_LENGTH = 64;
  private static final int MAX_QUERY_CHARS = 1024;
  private static final Pattern KV_SECRET_FIELD = Pattern.compile(
      "(?i)((?:password|currentPassword|newPassword|token|accessToken|refreshToken|secret|privateKey|apiKey|signature)=)([^&\\s]+)");
  private static final Pattern EMAIL_PATTERN =
      Pattern.compile("([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*(@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
  private static final Pattern CN_MOBILE_PATTERN =
      Pattern.compile("(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)");

  private final Tracer tracer;

  public TraceCorrelationWebFilter() {
    this((Tracer) null);
  }

  @Autowired
  public TraceCorrelationWebFilter(ObjectProvider<Tracer> tracerProvider) {
    this(tracerProvider != null ? tracerProvider.getIfAvailable() : null);
  }

  TraceCorrelationWebFilter(Tracer tracer) {
    this.tracer = tracer;
  }

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE + 5;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    return Mono.deferContextual(ctxView -> {
      long startNanos = System.nanoTime();
      Span activeSpan = resolveActiveSpan(ctxView);
      String activeTraceId = activeSpan != null && activeSpan.context() != null
          ? activeSpan.context().traceId()
          : null;
      String activeSpanId = activeSpan != null && activeSpan.context() != null
          ? activeSpan.context().spanId()
          : null;

      var parsedW3c = TraceHeaderPropagator.parseTraceparent(
          exchange.getRequest().getHeaders().getFirst(TraceHeaderPropagator.HEADER_TRACEPARENT));
      String traceId = firstValidTraceId(
          activeTraceId,
          parsedW3c.map(TraceHeaderPropagator.ParsedTrace::traceId).orElse(null),
          exchange.getRequest().getHeaders().getFirst(HEADER_TRACE_ID));
      String spanId = firstValidSpanId(
          activeSpanId,
          parsedW3c.map(TraceHeaderPropagator.ParsedTrace::spanId).orElse(null));

      String method = exchange.getRequest().getMethod() != null
          ? exchange.getRequest().getMethod().name() : "UNKNOWN";
      String path = exchange.getRequest().getURI().getPath();
      if (path == null || path.isEmpty()) {
        path = "/";
      }
      final String resolvedPath = path;
      final String maskedQuery = maskQuery(exchange.getRequest().getURI().getRawQuery());

      ServerHttpRequest mutatedRequest = exchange.getRequest().mutate()
          .headers(headers -> {
            headers.set(HEADER_TRACE_ID, traceId);
            headers.set(HEADER_SPAN_ID, spanId);
            TraceHeaderPropagator.formatTraceparent(traceId, spanId, true)
                .ifPresent(tp -> headers.set(TraceHeaderPropagator.HEADER_TRACEPARENT, tp));
          })
          .build();
      exchange.getResponse().getHeaders().set(HEADER_TRACE_ID, traceId);

      Mono<Void> downstream;
      MDC.put("traceId", traceId);
      MDC.put("spanId", spanId);
      MDC.put("httpMethod", method);
      MDC.put("httpPath", resolvedPath);
      if (!maskedQuery.isEmpty()) {
        MDC.put("httpQuery", maskedQuery);
      } else {
        MDC.remove("httpQuery");
      }
      try {
        downstream = chain.filter(exchange.mutate().request(mutatedRequest).build());
      } finally {
        // Never leave ThreadLocal MDC populated on the Netty event-loop thread across async boundaries.
        MDC.remove("traceId");
        MDC.remove("spanId");
        MDC.remove("httpMethod");
        MDC.remove("httpPath");
        MDC.remove("httpQuery");
      }
      return downstream
          .doFinally(signal -> {
            long durationMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
            HttpStatusCode statusCode = exchange.getResponse().getStatusCode();
            int status = statusCode != null ? statusCode.value() : 200;
            MDC.put("traceId", traceId);
            MDC.put("spanId", spanId);
            MDC.put("httpMethod", method);
            MDC.put("httpPath", resolvedPath);
            if (!maskedQuery.isEmpty()) {
              MDC.put("httpQuery", maskedQuery);
            }
            MDC.put("httpStatus", String.valueOf(status));
            MDC.put("durationMs", String.valueOf(durationMs));
            try {
              if (!resolvedPath.startsWith("/actuator/")) {
                if (status >= 500) {
                  log.error("GATEWAY {} {} -> {} ({} ms)", method, resolvedPath, status, durationMs);
                } else if (status >= 400) {
                  log.warn("GATEWAY {} {} -> {} ({} ms)", method, resolvedPath, status, durationMs);
                } else {
                  log.info("GATEWAY {} {} -> {} ({} ms)", method, resolvedPath, status, durationMs);
                }
              }
            } finally {
              MDC.remove("traceId");
              MDC.remove("spanId");
              MDC.remove("httpMethod");
              MDC.remove("httpPath");
              MDC.remove("httpQuery");
              MDC.remove("httpStatus");
              MDC.remove("durationMs");
            }
          });
    });
  }

  private Span resolveActiveSpan(ContextView ctxView) {
    if (ctxView != null && ctxView.hasKey(ObservationThreadLocalAccessor.KEY)) {
      Object obsObj = ctxView.get(ObservationThreadLocalAccessor.KEY);
      if (obsObj instanceof Observation observation) {
        TracingObservationHandler.TracingContext tracingCtx =
            observation.getContext().get(TracingObservationHandler.TracingContext.class);
        if (tracingCtx != null && tracingCtx.getSpan() != null) {
          return tracingCtx.getSpan();
        }
      }
    }
    return tracer != null ? tracer.currentSpan() : null;
  }

  private static String firstValidTraceId(String primary, String secondary, String tertiary) {
    for (String candidate : new String[] {primary, secondary, tertiary}) {
      if (candidate != null) {
        String trimmed = candidate.trim();
        if (!trimmed.isEmpty() && trimmed.length() <= MAX_TRACE_ID_LENGTH
            && trimmed.matches("[A-Za-z0-9\\-_]+")) {
          return trimmed;
        }
      }
    }
    return UUID.randomUUID().toString().replace("-", "");
  }

  private static String firstValidSpanId(String primary, String secondary) {
    for (String candidate : new String[] {primary, secondary}) {
      if (candidate != null) {
        String trimmed = candidate.trim();
        if (!trimmed.isEmpty() && trimmed.length() <= 32
            && trimmed.matches("[A-Za-z0-9\\-_]+")) {
          return trimmed;
        }
      }
    }
    return generateSpanId();
  }

  static String maskQuery(String rawQuery) {
    if (rawQuery == null || rawQuery.isBlank()) {
      return "";
    }
    String masked = KV_SECRET_FIELD.matcher(rawQuery).replaceAll("$1***");
    masked = EMAIL_PATTERN.matcher(masked).replaceAll("$1***$2");
    masked = CN_MOBILE_PATTERN.matcher(masked).replaceAll("$1****$2");
    String singleLine = masked.replace('\r', ' ').replace('\n', ' ').trim();
    if (singleLine.length() > MAX_QUERY_CHARS) {
      return singleLine.substring(0, MAX_QUERY_CHARS) + "...(truncated)";
    }
    return singleLine;
  }

  static String normalizeTraceId(String incoming) {
    if (incoming != null) {
      String trimmed = incoming.trim();
      if (!trimmed.isEmpty() && trimmed.length() <= MAX_TRACE_ID_LENGTH
          && trimmed.matches("[A-Za-z0-9\\-_]+")) {
        return trimmed;
      }
    }
    return UUID.randomUUID().toString().replace("-", "");
  }

  static String generateSpanId() {
    return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
  }
}
