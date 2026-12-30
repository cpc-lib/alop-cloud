package cc.ivera.alop.framework.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class DownstreamTraceMdcFilterTest {

  @Test
  void propagatesTraceAndVerifiedTenantContextIntoMdcAndClearsInFinally() throws Exception {
    DownstreamTraceMdcFilter filter = new DownstreamTraceMdcFilter();
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/admin/v1/bills");
    request.setQueryString("status=ISSUED&token=secretQueryTok");
    request.addHeader(DownstreamTraceMdcFilter.HEADER_TRACE_ID, "trace-e2e-001");
    request.addHeader(DownstreamTraceMdcFilter.HEADER_SPAN_ID, "span-e2e-001");
    request.addHeader("X-Tenant-Id", "9999");
    request.addHeader("X-User-Id", "8888");
    request.setAttribute(
        DownstreamTenantJwtFilter.TENANT_CONTEXT_ATTRIBUTE,
        new TenantContext(1001L, 11L, 101L));
    MockHttpServletResponse response = new MockHttpServletResponse();

    AtomicReference<String> observedTrace = new AtomicReference<>();
    AtomicReference<String> observedSpan = new AtomicReference<>();
    AtomicReference<String> observedTenant = new AtomicReference<>();
    AtomicReference<String> observedUser = new AtomicReference<>();
    AtomicReference<String> observedMethod = new AtomicReference<>();
    AtomicReference<String> observedPath = new AtomicReference<>();
    AtomicReference<String> observedQuery = new AtomicReference<>();

    filter.doFilter(request, response, (req, res) -> {
      observedTrace.set(MDC.get(DownstreamTraceMdcFilter.MDC_TRACE_ID));
      observedSpan.set(MDC.get(DownstreamTraceMdcFilter.MDC_SPAN_ID));
      observedTenant.set(MDC.get(DownstreamTraceMdcFilter.MDC_TENANT_ID));
      observedUser.set(MDC.get(DownstreamTraceMdcFilter.MDC_USER_ID));
      observedMethod.set(MDC.get(DownstreamTraceMdcFilter.MDC_HTTP_METHOD));
      observedPath.set(MDC.get(DownstreamTraceMdcFilter.MDC_HTTP_PATH));
      observedQuery.set(MDC.get(DownstreamTraceMdcFilter.MDC_HTTP_QUERY));
    });

    assertEquals("trace-e2e-001", observedTrace.get());
    assertEquals("span-e2e-001", observedSpan.get());
    assertEquals("1001", observedTenant.get());
    assertEquals("101", observedUser.get());
    assertEquals("GET", observedMethod.get());
    assertEquals("/api/admin/v1/bills", observedPath.get());
    assertEquals("status=ISSUED&token=***", observedQuery.get());
    assertEquals("trace-e2e-001", response.getHeader(DownstreamTraceMdcFilter.HEADER_TRACE_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_TRACE_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_SPAN_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_TENANT_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_USER_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_HTTP_METHOD));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_HTTP_PATH));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_HTTP_QUERY));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_HTTP_STATUS));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_DURATION_MS));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_REQUEST_BODY));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_RESPONSE_BODY));
  }

  @Test
  void copiesUntouchedResponsePayloadWhileMaskingSecretsAndTruncatingOversizedBodies() throws Exception {
    DownstreamTraceMdcFilter filter = new DownstreamTraceMdcFilter();
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/admin/v1/auth/login");
    request.setContentType("application/json");
    String rawReq = "{\"account\":\"alice\",\"password\":\"DemoPass#2026\",\"phone\":\"13812345678\"}";
    request.setContent(rawReq.getBytes(StandardCharsets.UTF_8));
    MockHttpServletResponse response = new MockHttpServletResponse();

    String rawResp = "{\"code\":\"0\",\"data\":{\"assetId\":411129798673367040,\"idCard\":\"11010119900101123X\",\"token\":\"eyJhbGciOi.real.jwt\",\"email\":\"alice@example.com\"}}";
    filter.doFilter(request, response, (req, res) -> {
      // Simulate controller reading request body and writing JSON response
      byte[] bodyRead = req.getInputStream().readAllBytes();
      assertEquals(rawReq, new String(bodyRead, StandardCharsets.UTF_8));
      res.setContentType("application/json");
      res.getWriter().write(rawResp);
    });

    // Client MUST receive the exact unmodified response body
    assertEquals(rawResp, response.getContentAsString());

    // Masking helper protects secrets & PII without corrupting 18-digit Snowflake IDs
    String maskedReq = DownstreamTraceMdcFilter.maskAndTruncate(rawReq);
    assertFalse(maskedReq.contains("DemoPass#2026"));
    assertFalse(maskedReq.contains("13812345678"));
    assertTrue(maskedReq.contains("\"password\":\"***\""));
    assertTrue(maskedReq.contains("138****5678"));

    String maskedResp = DownstreamTraceMdcFilter.maskAndTruncate(rawResp);
    assertFalse(maskedResp.contains("eyJhbGciOi.real.jwt"));
    assertFalse(maskedResp.contains("alice@example.com"));
    assertFalse(maskedResp.contains("11010119900101123X"));
    assertTrue(maskedResp.contains("\"assetId\":411129798673367040"));
    assertTrue(maskedResp.contains("\"idCard\":\"1101**********123X\""));
    assertTrue(maskedResp.contains("\"token\":\"***\""));
    assertTrue(maskedResp.contains("a***@example.com"));

    // Oversized body truncation
    String huge = "a".repeat(DownstreamTraceMdcFilter.MAX_LOGGED_BODY_CHARS + 500);
    String truncated = DownstreamTraceMdcFilter.maskAndTruncate(huge);
    assertTrue(truncated.endsWith("...(truncated)"));
    assertEquals(DownstreamTraceMdcFilter.MAX_LOGGED_BODY_CHARS + "...(truncated)".length(), truncated.length());
  }

  @Test
  void ignoresClientTenantHeaderWhenUnauthenticatedAndGeneratesSafeTraceId() throws Exception {
    DownstreamTraceMdcFilter filter = new DownstreamTraceMdcFilter();
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
    request.addHeader(DownstreamTraceMdcFilter.HEADER_TRACE_ID, "bad\r\nheader");
    request.addHeader("X-Tenant-Id", "9999");
    MockHttpServletResponse response = new MockHttpServletResponse();

    AtomicReference<String> observedTrace = new AtomicReference<>();
    AtomicReference<String> observedTenant = new AtomicReference<>();

    filter.doFilter(request, response, (req, res) -> {
      observedTrace.set(MDC.get(DownstreamTraceMdcFilter.MDC_TRACE_ID));
      observedTenant.set(MDC.get(DownstreamTraceMdcFilter.MDC_TENANT_ID));
    });

    assertNotNull(observedTrace.get());
    assertTrue(observedTrace.get().matches("[A-Za-z0-9]{32}"));
    assertNull(observedTenant.get());
    assertEquals(observedTrace.get(), response.getHeader(DownstreamTraceMdcFilter.HEADER_TRACE_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_TRACE_ID));
  }

  @Test
  void prefersActiveBraveMdcOrW3cTraceparentForZipkinLogCorrelation() throws Exception {
    DownstreamTraceMdcFilter filter = new DownstreamTraceMdcFilter();

    // Case 1: W3C traceparent takes precedence over X-Trace-Id
    MockHttpServletRequest w3cReq = new MockHttpServletRequest("GET", "/api/admin/v1/assets");
    w3cReq.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
    w3cReq.addHeader(DownstreamTraceMdcFilter.HEADER_TRACE_ID, "legacy-other-id");
    MockHttpServletResponse w3cResp = new MockHttpServletResponse();
    AtomicReference<String> seenTrace = new AtomicReference<>();
    AtomicReference<String> seenSpan = new AtomicReference<>();
    filter.doFilter(w3cReq, w3cResp, (req, res) -> {
      seenTrace.set(MDC.get(DownstreamTraceMdcFilter.MDC_TRACE_ID));
      seenSpan.set(MDC.get(DownstreamTraceMdcFilter.MDC_SPAN_ID));
    });
    assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", seenTrace.get());
    assertEquals("00f067aa0ba902b7", seenSpan.get());
    assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", w3cResp.getHeader(DownstreamTraceMdcFilter.HEADER_TRACE_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_TRACE_ID));

    // Case 2: Outer Brave MDC traceId/spanId is preserved and restored in finally
    MDC.put(DownstreamTraceMdcFilter.MDC_TRACE_ID, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
    MDC.put(DownstreamTraceMdcFilter.MDC_SPAN_ID, "bbbbbbbbbbbbbbbb");
    try {
      MockHttpServletRequest req2 = new MockHttpServletRequest("GET", "/api/admin/v1/assets");
      MockHttpServletResponse resp2 = new MockHttpServletResponse();
      filter.doFilter(req2, resp2, (req, res) -> {
        assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", MDC.get(DownstreamTraceMdcFilter.MDC_TRACE_ID));
        assertEquals("bbbbbbbbbbbbbbbb", MDC.get(DownstreamTraceMdcFilter.MDC_SPAN_ID));
      });
      assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", resp2.getHeader(DownstreamTraceMdcFilter.HEADER_TRACE_ID));
      assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", MDC.get(DownstreamTraceMdcFilter.MDC_TRACE_ID));
      assertEquals("bbbbbbbbbbbbbbbb", MDC.get(DownstreamTraceMdcFilter.MDC_SPAN_ID));
    } finally {
      MDC.remove(DownstreamTraceMdcFilter.MDC_TRACE_ID);
      MDC.remove(DownstreamTraceMdcFilter.MDC_SPAN_ID);
    }
  }

  @Test
  void clearsAllMdcKeysEvenWhenCopyBodyToResponseThrowsIoException() {
    DownstreamTraceMdcFilter filter = new DownstreamTraceMdcFilter();
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/admin/v1/assets");
    request.addHeader(DownstreamTraceMdcFilter.HEADER_TRACE_ID, "trace-abort-999");
    request.setAttribute(
        DownstreamTenantJwtFilter.TENANT_CONTEXT_ATTRIBUTE,
        new TenantContext(1001L, 11L, 101L));

    MockHttpServletResponse brokenResponse = new MockHttpServletResponse() {
      @Override
      public jakarta.servlet.ServletOutputStream getOutputStream() {
        return new jakarta.servlet.ServletOutputStream() {
          @Override public boolean isReady() { return true; }
          @Override public void setWriteListener(jakarta.servlet.WriteListener writeListener) {}
          @Override public void write(int b) throws java.io.IOException {
            throw new java.io.IOException("Broken pipe (ClientAbortException)");
          }
          @Override public void write(byte[] b, int off, int len) throws java.io.IOException {
            throw new java.io.IOException("Broken pipe (ClientAbortException)");
          }
        };
      }
    };

    org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () ->
        filter.doFilter(request, brokenResponse, (req, res) -> {
          res.setContentType("application/json");
          res.getWriter().write("{\"ok\":true}");
        }));

    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_TRACE_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_SPAN_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_TENANT_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_USER_ID));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_HTTP_PATH));
    assertNull(MDC.get(DownstreamTraceMdcFilter.MDC_HTTP_STATUS));
  }
}
