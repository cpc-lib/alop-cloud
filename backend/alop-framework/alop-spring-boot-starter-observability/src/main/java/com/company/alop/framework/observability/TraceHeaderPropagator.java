package com.company.alop.framework.observability;

import java.net.http.HttpRequest;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.MDC;

/**
 * W3C {@code traceparent} + {@code X-Trace-Id} propagation helper for raw JDK {@link HttpRequest}
 * inter-service calls and edge/downstream trace correlation.
 */
public final class TraceHeaderPropagator {

  public static final String HEADER_TRACEPARENT = "traceparent";

  private static final Pattern TRACEPARENT_PATTERN = Pattern.compile(
      "^00-([0-9a-fA-F]{32})-([0-9a-fA-F]{16})-([0-9a-fA-F]{2})$");
  private static final Pattern HEX_32 = Pattern.compile("^[0-9a-fA-F]{32}$");
  private static final Pattern HEX_16 = Pattern.compile("^[0-9a-fA-F]{16}$");
  private static final String ZERO_TRACE_ID = "00000000000000000000000000000000";
  private static final String ZERO_SPAN_ID = "0000000000000000";

  private TraceHeaderPropagator() {}

  public record ParsedTrace(String traceId, String spanId, boolean sampled) {}

  public static Optional<ParsedTrace> parseTraceparent(String traceparent) {
    if (traceparent == null || traceparent.isBlank()) {
      return Optional.empty();
    }
    Matcher matcher = TRACEPARENT_PATTERN.matcher(traceparent.trim());
    if (!matcher.matches()) {
      return Optional.empty();
    }
    String traceId = matcher.group(1).toLowerCase(Locale.ROOT);
    String spanId = matcher.group(2).toLowerCase(Locale.ROOT);
    int flags = Integer.parseInt(matcher.group(3), 16);
    if (ZERO_TRACE_ID.equals(traceId) || ZERO_SPAN_ID.equals(spanId)) {
      return Optional.empty();
    }
    return Optional.of(new ParsedTrace(traceId, spanId, (flags & 0x01) == 1));
  }

  public static Optional<String> formatTraceparent(String traceId, String spanId, boolean sampled) {
    if (traceId == null || spanId == null) {
      return Optional.empty();
    }
    String cleanTrace = traceId.trim().toLowerCase(Locale.ROOT);
    String cleanSpan = spanId.trim().toLowerCase(Locale.ROOT);
    if (cleanTrace.length() == 16 && HEX_16.matcher(cleanTrace).matches()) {
      cleanTrace = "0000000000000000" + cleanTrace;
    }
    if (!HEX_32.matcher(cleanTrace).matches() || !HEX_16.matcher(cleanSpan).matches()) {
      return Optional.empty();
    }
    if (ZERO_TRACE_ID.equals(cleanTrace) || ZERO_SPAN_ID.equals(cleanSpan)) {
      return Optional.empty();
    }
    return Optional.of("00-" + cleanTrace + "-" + cleanSpan + "-" + (sampled ? "01" : "00"));
  }

  /**
   * Injects active SLF4J MDC {@code traceId}/{@code spanId} into an outgoing JDK
   * {@link HttpRequest.Builder} using both W3C {@code traceparent} (for Zipkin/Brave)
   * and {@code X-Trace-Id}/{@code X-Span-Id} (for ALOP edge/log correlation).
   */
  public static HttpRequest.Builder injectCurrentTrace(HttpRequest.Builder builder) {
    if (builder == null) {
      return null;
    }
    String traceId = MDC.get("traceId");
    String spanId = MDC.get("spanId");
    if (traceId != null && !traceId.isBlank()) {
      String cleanTrace = traceId.trim();
      builder.header(CorrelationHeaders.TRACE_ID, cleanTrace);
      if (spanId != null && !spanId.isBlank()) {
        String cleanSpan = spanId.trim();
        builder.header(CorrelationHeaders.SPAN_ID, cleanSpan);
        formatTraceparent(cleanTrace, cleanSpan, true)
            .ifPresent(tp -> builder.header(HEADER_TRACEPARENT, tp));
      }
    }
    return builder;
  }
}
