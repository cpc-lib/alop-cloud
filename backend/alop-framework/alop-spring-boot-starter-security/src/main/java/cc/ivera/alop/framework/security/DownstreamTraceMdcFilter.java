package cc.ivera.alop.framework.security;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Downstream Servlet MDC & structured HTTP access-logging filter shared by all 21 backend microservices.
 *
 * <p>Runs right after {@link DownstreamTenantJwtFilter} so that {@code tenantId} and
 * {@code userId} are read <b>exclusively</b> from the verified {@link TenantContext}
 * request attribute (never from untrusted client {@code X-Tenant-Id} / {@code X-User-Id}
 * headers). Emits a structured access log with {@code httpMethod}, {@code httpPath},
 * {@code httpQuery}, {@code httpStatus}, {@code durationMs}, plus masked &amp; bounded
 * {@code requestBody} and {@code responseBody} for ELK/Kibana diagnostics, and clears
 * all MDC keys in {@code finally}.
 */
public class DownstreamTraceMdcFilter extends OncePerRequestFilter implements Ordered {

  private static final Logger log = LoggerFactory.getLogger(DownstreamTraceMdcFilter.class);

  public static final String HEADER_TRACE_ID = "X-Trace-Id";
  public static final String HEADER_SPAN_ID = "X-Span-Id";
  public static final String HEADER_TRACEPARENT = "traceparent";
  public static final String MDC_TRACE_ID = "traceId";
  public static final String MDC_SPAN_ID = "spanId";
  public static final String MDC_TENANT_ID = "tenantId";
  public static final String MDC_USER_ID = "userId";
  public static final String MDC_HTTP_METHOD = "httpMethod";
  public static final String MDC_HTTP_PATH = "httpPath";
  public static final String MDC_HTTP_QUERY = "httpQuery";
  public static final String MDC_HTTP_STATUS = "httpStatus";
  public static final String MDC_DURATION_MS = "durationMs";
  public static final String MDC_REQUEST_BODY = "requestBody";
  public static final String MDC_RESPONSE_BODY = "responseBody";

  private static final int MAX_TRACE_ID_LENGTH = 64;
  private static final int MAX_SPAN_ID_LENGTH = 32;
  private static final int MAX_CACHED_BYTES = 8 * 1024;
  static final int MAX_LOGGED_BODY_CHARS = 2048;

  private static final Pattern TRACEPARENT_PATTERN = Pattern.compile(
      "^00-([0-9a-fA-F]{32})-([0-9a-fA-F]{16})-[0-9a-fA-F]{2}$");
  private static final String ZERO_TRACE_ID = "00000000000000000000000000000000";
  private static final String ZERO_SPAN_ID = "0000000000000000";

  private final Tracer tracer;

  public DownstreamTraceMdcFilter() {
    this(null);
  }

  public DownstreamTraceMdcFilter(Tracer tracer) {
    this.tracer = tracer;
  }

  private static final Pattern JSON_SECRET_FIELD = Pattern.compile(
      "(?i)(\"(?:password|currentPassword|newPassword|token|accessToken|refreshToken|secret|privateKey|apiKey|signature|captchaToken)\"\\s*:\\s*\")([^\"]*)(\")");
  private static final Pattern KV_SECRET_FIELD = Pattern.compile(
      "(?i)((?:password|currentPassword|newPassword|token|accessToken|refreshToken|secret|privateKey|apiKey)=)([^&\\s]+)");
  private static final Pattern BEARER_PATTERN =
      Pattern.compile("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]+");
  private static final Pattern EMAIL_PATTERN =
      Pattern.compile("([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*(@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
  private static final Pattern CN_MOBILE_PATTERN =
      Pattern.compile("(?<![\\d:,\\[])(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)");
  private static final Pattern CN_ID_CARD_PATTERN =
      Pattern.compile("(?<![\\d:,\\[])([1-6]\\d{3})\\d{2}(?:19|20)\\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01])(\\d{3}[0-9Xx])(?!\\d)");

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE + 10;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request,
      HttpServletResponse response,
      FilterChain filterChain) throws ServletException, IOException {
    long startNanos = System.nanoTime();
    String prevMdcTraceId = MDC.get(MDC_TRACE_ID);
    String prevMdcSpanId = MDC.get(MDC_SPAN_ID);
    Span currentSpan = tracer != null ? tracer.currentSpan() : null;
    String activeTraceId = currentSpan != null && currentSpan.context() != null
        ? currentSpan.context().traceId()
        : prevMdcTraceId;
    String activeSpanId = currentSpan != null && currentSpan.context() != null
        ? currentSpan.context().spanId()
        : prevMdcSpanId;

    String[] w3c = parseTraceparent(request.getHeader(HEADER_TRACEPARENT));
    String traceId = firstValidId(activeTraceId, w3c[0], request.getHeader(HEADER_TRACE_ID), MAX_TRACE_ID_LENGTH, 32);
    String spanId = firstValidId(activeSpanId, w3c[1], request.getHeader(HEADER_SPAN_ID), MAX_SPAN_ID_LENGTH, 16);
    String method = request.getMethod() == null ? "UNKNOWN" : request.getMethod();
    String path = request.getRequestURI() == null ? "/" : request.getRequestURI();
    String maskedQuery = maskAndTruncate(request.getQueryString());
    response.setHeader(HEADER_TRACE_ID, traceId);

    boolean probe = isProbePath(path);
    HttpServletRequest effectiveRequest = probe ? request : wrapRequest(request);
    ContentCachingResponseWrapper responseWrapper = probe ? null : wrapResponse(response);
    HttpServletResponse effectiveResponse = responseWrapper != null ? responseWrapper : response;

    MDC.put(MDC_TRACE_ID, traceId);
    MDC.put(MDC_SPAN_ID, spanId);
    MDC.put(MDC_HTTP_METHOD, method);
    MDC.put(MDC_HTTP_PATH, path);
    if (!maskedQuery.isEmpty()) {
      MDC.put(MDC_HTTP_QUERY, maskedQuery);
    }
    bindVerifiedTenant(request, currentSpan);
    try {
      filterChain.doFilter(effectiveRequest, effectiveResponse);
    } finally {
      try {
        Span spanAtEnd = currentSpan != null ? currentSpan : (tracer != null ? tracer.currentSpan() : null);
        bindVerifiedTenant(effectiveRequest, spanAtEnd);
        long durationMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        int status = effectiveResponse.getStatus();
        MDC.put(MDC_HTTP_STATUS, String.valueOf(status));
        MDC.put(MDC_DURATION_MS, String.valueOf(durationMs));
        if (!probe) {
          String reqBody = extractRequestBody(effectiveRequest);
          String respBody = extractResponseBody(responseWrapper);
          if (!reqBody.isEmpty()) {
            MDC.put(MDC_REQUEST_BODY, reqBody);
          }
          if (!respBody.isEmpty()) {
            MDC.put(MDC_RESPONSE_BODY, respBody);
          }
          if (status >= 500) {
            log.error("HTTP {} {} -> {} ({} ms)", method, path, status, durationMs);
          } else if (status >= 400) {
            log.warn("HTTP {} {} -> {} ({} ms)", method, path, status, durationMs);
          } else {
            log.info("HTTP {} {} -> {} ({} ms)", method, path, status, durationMs);
          }
        }
      } finally {
        try {
          if (responseWrapper != null) {
            responseWrapper.copyBodyToResponse();
          }
        } finally {
          if (prevMdcTraceId != null) {
            MDC.put(MDC_TRACE_ID, prevMdcTraceId);
          } else {
            MDC.remove(MDC_TRACE_ID);
          }
          if (prevMdcSpanId != null) {
            MDC.put(MDC_SPAN_ID, prevMdcSpanId);
          } else {
            MDC.remove(MDC_SPAN_ID);
          }
          MDC.remove(MDC_TENANT_ID);
          MDC.remove(MDC_USER_ID);
          MDC.remove(MDC_HTTP_METHOD);
          MDC.remove(MDC_HTTP_PATH);
          MDC.remove(MDC_HTTP_QUERY);
          MDC.remove(MDC_HTTP_STATUS);
          MDC.remove(MDC_DURATION_MS);
          MDC.remove(MDC_REQUEST_BODY);
          MDC.remove(MDC_RESPONSE_BODY);
        }
      }
    }
  }

  private static HttpServletRequest wrapRequest(HttpServletRequest request) {
    if (request instanceof ContentCachingRequestWrapper) {
      return request;
    }
    return isTextContentType(request.getContentType())
        ? new ContentCachingRequestWrapper(request, MAX_CACHED_BYTES)
        : request;
  }

  private static ContentCachingResponseWrapper wrapResponse(HttpServletResponse response) {
    return response instanceof ContentCachingResponseWrapper wrapper
        ? wrapper
        : new ContentCachingResponseWrapper(response);
  }

  private static String extractRequestBody(HttpServletRequest request) {
    if (!(request instanceof ContentCachingRequestWrapper wrapper)) {
      return "";
    }
    byte[] bytes = wrapper.getContentAsByteArray();
    if (bytes.length == 0 || !isTextContentType(wrapper.getContentType())) {
      return "";
    }
    return maskAndTruncate(new String(bytes, StandardCharsets.UTF_8));
  }

  private static String extractResponseBody(ContentCachingResponseWrapper wrapper) {
    if (wrapper == null) {
      return "";
    }
    byte[] bytes = wrapper.getContentAsByteArray();
    if (bytes.length == 0 || !isTextContentType(wrapper.getContentType())) {
      return "";
    }
    return maskAndTruncate(new String(bytes, StandardCharsets.UTF_8));
  }

  static boolean isTextContentType(String contentType) {
    if (contentType == null || contentType.isBlank()) {
      return false;
    }
    String lower = contentType.toLowerCase(Locale.ROOT);
    return lower.contains("application/json")
        || lower.contains("+json")
        || lower.contains("application/x-www-form-urlencoded")
        || lower.startsWith("text/");
  }

  static String maskAndTruncate(String raw) {
    if (raw == null || raw.isBlank()) {
      return "";
    }
    String masked = JSON_SECRET_FIELD.matcher(raw).replaceAll("$1***$3");
    masked = KV_SECRET_FIELD.matcher(masked).replaceAll("$1***");
    masked = BEARER_PATTERN.matcher(masked).replaceAll("$1***");
    masked = EMAIL_PATTERN.matcher(masked).replaceAll("$1***$2");
    masked = CN_ID_CARD_PATTERN.matcher(masked).replaceAll("$1**********$2");
    masked = CN_MOBILE_PATTERN.matcher(masked).replaceAll("$1****$2");
    String singleLine = masked.replace('\r', ' ').replace('\n', ' ').trim();
    if (singleLine.length() > MAX_LOGGED_BODY_CHARS) {
      return singleLine.substring(0, MAX_LOGGED_BODY_CHARS) + "...(truncated)";
    }
    return singleLine;
  }

  private static void bindVerifiedTenant(HttpServletRequest request, Span currentSpan) {
    Object attr = request.getAttribute(DownstreamTenantJwtFilter.TENANT_CONTEXT_ATTRIBUTE);
    if (attr instanceof TenantContext tenantContext) {
      String tenantId = String.valueOf(tenantContext.tenantId());
      String userId = String.valueOf(tenantContext.userId());
      MDC.put(MDC_TENANT_ID, tenantId);
      MDC.put(MDC_USER_ID, userId);
      if (currentSpan != null) {
        currentSpan.tag("alop.tenant.id", tenantId);
        currentSpan.tag("alop.user.id", userId);
      }
    }
  }

  private static String[] parseTraceparent(String traceparent) {
    if (traceparent != null && !traceparent.isBlank()) {
      Matcher matcher = TRACEPARENT_PATTERN.matcher(traceparent.trim());
      if (matcher.matches()) {
        String tid = matcher.group(1).toLowerCase(Locale.ROOT);
        String sid = matcher.group(2).toLowerCase(Locale.ROOT);
        if (!ZERO_TRACE_ID.equals(tid) && !ZERO_SPAN_ID.equals(sid)) {
          return new String[] {tid, sid};
        }
      }
    }
    return new String[] {null, null};
  }

  private static String firstValidId(
      String primary, String secondary, String tertiary, int maxLength, int generatedLength) {
    for (String candidate : new String[] {primary, secondary, tertiary}) {
      if (candidate != null) {
        String trimmed = candidate.trim();
        if (!trimmed.isEmpty() && trimmed.length() <= maxLength && trimmed.matches("[A-Za-z0-9\\-_]+")) {
          return trimmed;
        }
      }
    }
    return UUID.randomUUID().toString().replace("-", "").substring(0, generatedLength);
  }

  private static boolean isProbePath(String path) {
    return path.startsWith("/actuator/");
  }

  static String normalizeId(String incoming, int maxLength, int generatedLength) {
    if (incoming != null) {
      String trimmed = incoming.trim();
      if (!trimmed.isEmpty() && trimmed.length() <= maxLength && trimmed.matches("[A-Za-z0-9\\-_]+")) {
        return trimmed;
      }
    }
    return UUID.randomUUID().toString().replace("-", "").substring(0, generatedLength);
  }
}
