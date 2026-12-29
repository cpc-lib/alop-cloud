package cc.ivera.alop.framework.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Fail-closed guard for the internal service-to-service zone ({@code /internal/**} by default).
 *
 * <p>The downstream JWT filter deliberately protects only browser-facing {@code /api/} traffic.
 * Internal calls therefore need their own proof of origin: a constant-time verified
 * {@code X-Internal-Token}, a verified mTLS peer certificate from an explicit allowlist, or both.
 * A single positive {@code X-Tenant-Id} is required and reject-with-403 when absent or malformed,
 * so a missing tenant can never silently widen to "all tenants".
 *
 * <p>When {@code alop.security.internal.enabled=false} the filter is a pass-through, allowing
 * per-service rollout.
 */
public class InternalZoneGuardFilter extends OncePerRequestFilter implements Ordered {

  private static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 10;
  private static final ThreadLocal<String> VERIFIED_TOKEN = new ThreadLocal<>();

  private final boolean enabled;
  private final String pathPrefix;
  private final String configuredToken;
  private final InternalTokenVerifier tokenVerifier;
  private final boolean requireMtls;
  private final Set<String> allowedCallerIdentities;
  private final Set<String> tenantHeaderExemptPaths;
  private final Set<String> tenantHeaderExemptPathPrefixes;

  public InternalZoneGuardFilter(InternalZoneSecurityProperties properties) {
    Objects.requireNonNull(properties, "properties must not be null");
    properties.validate();
    this.enabled = properties.isEnabled();
    this.pathPrefix = properties.getPathPrefix();
    this.configuredToken = properties.getToken() == null ? "" : properties.getToken().trim();
    this.tokenVerifier = new InternalTokenVerifier(this.configuredToken);
    this.requireMtls = properties.isRequireMtls();
    this.allowedCallerIdentities = Set.copyOf(properties.getAllowedCallerIdentities());
    this.tenantHeaderExemptPaths = Set.copyOf(properties.getTenantHeaderExemptPaths());
    this.tenantHeaderExemptPathPrefixes =
        Set.copyOf(properties.getTenantHeaderExemptPathPrefixes());
  }

  /**
   * Returns {@code true} only when the current request thread was already authenticated by an
   * enabled {@link InternalZoneGuardFilter} against the exact {@code expectedToken} (constant-time).
   * Allows downstream {@link InternalTokenVerifier} checks to interoperate after
   * {@link InternalHeaderStrippingWrapper} strips the raw {@code X-Internal-Token} header.
   */
  static boolean isCurrentRequestVerifiedFor(String expectedToken) {
    if (expectedToken == null || expectedToken.isEmpty()) {
      return false;
    }
    String verified = VERIFIED_TOKEN.get();
    if (verified == null || verified.isEmpty()) {
      return false;
    }
    return MessageDigest.isEqual(
        expectedToken.getBytes(StandardCharsets.UTF_8),
        verified.getBytes(StandardCharsets.UTF_8));
  }

  @Override
  public int getOrder() {
    return ORDER;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    if (!enabled) {
      filterChain.doFilter(request, response);
      return;
    }
    String rawUri = request.getRequestURI();
    if (!isInternalPath(rawUri)) {
      filterChain.doFilter(new InternalHeaderStrippingWrapper(request), response);
      return;
    }
    if (isMalformedPath(rawUri)) {
      writeError(response, request, HttpServletResponse.SC_FORBIDDEN,
          "INTERNAL_PATH_INVALID", "Internal request path is not canonical");
      return;
    }
    if (tokenVerifier.isConfigured()) {
      InternalTokenVerifier.Result result =
          tokenVerifier.verify(request.getHeader(InternalTokenVerifier.HEADER_NAME));
      if (result != InternalTokenVerifier.Result.ALLOWED) {
        writeError(response, request, HttpServletResponse.SC_FORBIDDEN,
            "INTERNAL_TOKEN_REQUIRED", "A valid X-Internal-Token is required");
        return;
      }
    }
    if (requireMtls && !isAllowedCaller(request)) {
      writeError(response, request, HttpServletResponse.SC_FORBIDDEN,
          "MTLS_CALLER_FORBIDDEN", "Verified mTLS caller identity is not authorized");
      return;
    }
    if (!isTenantHeaderExempt(rawUri)) {
      String tenantRaw = request.getHeader(DownstreamTenantJwtFilter.TENANT_ID_HEADER);
      if (!isSinglePositiveId(tenantRaw)) {
        writeError(response, request, HttpServletResponse.SC_FORBIDDEN,
            "INTERNAL_TENANT_REQUIRED", "Exactly one positive X-Tenant-Id is required");
        return;
      }
    }
    try {
      if (tokenVerifier.isConfigured()) {
        VERIFIED_TOKEN.set(configuredToken);
      }
      filterChain.doFilter(new InternalHeaderStrippingWrapper(request), response);
    } finally {
      VERIFIED_TOKEN.remove();
    }
  }

  private boolean isTenantHeaderExempt(String rawUri) {
    if (tenantHeaderExemptPaths.contains(rawUri)) {
      return true;
    }
    for (String prefix : tenantHeaderExemptPathPrefixes) {
      if (rawUri.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  private boolean isInternalPath(String rawUri) {
    return rawUri != null && rawUri.startsWith(pathPrefix);
  }

  private static boolean isMalformedPath(String rawUri) {
    return rawUri.contains("%") || rawUri.contains("//")
        || rawUri.contains("..") || rawUri.contains("\\");
  }

  private boolean isAllowedCaller(HttpServletRequest request) {
    Object attr = request.getAttribute(MtlsCallerAllowlistFilter.X509_ATTRIBUTE);
    if (!(attr instanceof X509Certificate[] certs) || certs.length == 0 || certs[0] == null) {
      return false;
    }
    Set<String> identities = MtlsCallerAllowlistFilter.extractIdentities(certs[0]);
    return identities.stream().anyMatch(allowedCallerIdentities::contains);
  }

  private static boolean isSinglePositiveId(String raw) {
    return raw != null && raw.matches("[1-9][0-9]*");
  }

  private void writeError(
      HttpServletResponse response, HttpServletRequest request, int status,
      String code, String message) throws IOException {
    String traceHeader = request.getHeader("X-Trace-Id");
    String traceId = (traceHeader != null && !traceHeader.isBlank())
        ? traceHeader.trim() : UUID.randomUUID().toString();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("message", message);
    body.put("traceId", traceId);
    response.setStatus(status);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.getWriter().write(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body));
  }

  /** Strips inbound internal credentials so controllers can never re-read a spoofed value. */
  private static final class InternalHeaderStrippingWrapper
      extends jakarta.servlet.http.HttpServletRequestWrapper {

    private InternalHeaderStrippingWrapper(HttpServletRequest request) {
      super(request);
    }

    @Override
    public String getHeader(String name) {
      return isInternalCredential(name) ? null : super.getHeader(name);
    }

    @Override
    public java.util.Enumeration<String> getHeaders(String name) {
      return isInternalCredential(name)
          ? Collections.emptyEnumeration() : super.getHeaders(name);
    }

    @Override
    public java.util.Enumeration<String> getHeaderNames() {
      List<String> kept = Collections.list(super.getHeaderNames()).stream()
          .filter(h -> !isInternalCredential(h))
          .toList();
      return Collections.enumeration(kept);
    }

    private static boolean isInternalCredential(String name) {
      if (name == null) {
        return false;
      }
      return InternalTokenVerifier.HEADER_NAME.equalsIgnoreCase(name.trim())
          || "x-alop-internal-token".equals(name.toLowerCase(Locale.ROOT));
    }
  }
}
