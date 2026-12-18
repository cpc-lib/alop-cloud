package com.company.alop.framework.security;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Fail-closed downstream Servlet filter implementing ADR-002 independent RS256 JWT + X-Tenant-Id
 * verification. Always scrubs spoofable identity headers (X-User-Id, X-Membership-Id, X-Alop-*)
 * and attaches the verified {@link TenantContext} to request attribute {@code alop.tenantContext}
 * and {@link TenantContextHolder}.
 */
public class DownstreamTenantJwtFilter extends OncePerRequestFilter implements Ordered {

  public static final String TENANT_CONTEXT_ATTRIBUTE = "alop.tenantContext";
  public static final String PERMISSIONS_ATTRIBUTE = "alop.permissions";
  public static final String DATA_SCOPE_ATTRIBUTE = "alop.dataScope";
  public static final String ORG_ID_ATTRIBUTE = "alop.orgId";
  public static final String TENANT_ID_HEADER = "X-Tenant-Id";
  private static final String REQUIRED_ALG = "RS256";
  private static final int MAX_TOKEN_LENGTH = 8192;

  private final JwtDecoder jwtDecoder;
  private final String expectedIssuer;
  private final String expectedAudience;
  private final String protectedPathPrefix;
  private final Set<String> exactPublicPaths;
  private final Clock clock;
  private final ObjectMapper objectMapper = new ObjectMapper();

  public DownstreamTenantJwtFilter(
      JwtDecoder jwtDecoder,
      String expectedIssuer,
      String expectedAudience,
      String protectedPathPrefix,
      Collection<String> publicPaths,
      Clock clock) {
    this.jwtDecoder = Objects.requireNonNull(jwtDecoder, "jwtDecoder must not be null");
    if (expectedIssuer == null || expectedIssuer.isBlank()) {
      throw new IllegalArgumentException("expectedIssuer is required");
    }
    if (expectedAudience == null || expectedAudience.isBlank()) {
      throw new IllegalArgumentException("expectedAudience is required");
    }
    if (protectedPathPrefix == null || !protectedPathPrefix.startsWith("/")) {
      throw new IllegalArgumentException("protectedPathPrefix must start with '/'");
    }
    this.expectedIssuer = expectedIssuer.trim();
    this.expectedAudience = expectedAudience.trim();
    this.protectedPathPrefix = protectedPathPrefix;
    Set<String> validated = new LinkedHashSet<>();
    if (publicPaths != null) {
      for (String p : publicPaths) {
        DownstreamJwtSecurityProperties.validateExactPath(p);
        validated.add(p);
      }
    }
    this.exactPublicPaths = Set.copyOf(validated);
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    // Always scrub spoofable identity headers and pre-existing security attributes.
    request.removeAttribute(TENANT_CONTEXT_ATTRIBUTE);
    request.removeAttribute(PERMISSIONS_ATTRIBUTE);
    request.removeAttribute(DATA_SCOPE_ATTRIBUTE);
    request.removeAttribute(ORG_ID_ATTRIBUTE);
    TenantContextHolder.clear();
    HttpServletRequest scrubbedRequest = new ScrubbedIdentityRequestWrapper(request);

    String rawUri = request.getRequestURI();
    String contextPath = request.getContextPath();
    String appPath = (contextPath != null && !contextPath.isEmpty() && rawUri.startsWith(contextPath))
        ? rawUri.substring(contextPath.length())
        : rawUri;

    if (!requiresTenantJwt(appPath, rawUri)) {
      filterChain.doFilter(scrubbedRequest, response);
      return;
    }

    VerifiedPrincipal principal;
    try {
      principal = authenticate(scrubbedRequest);
    } catch (BusinessException ex) {
      writeError(response, ex.error().httpStatus(), ex.error().code(), ex.getMessage(), scrubbedRequest);
      return;
    } catch (RuntimeException ex) {
      writeError(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE,
          "SECURITY_UNAVAILABLE", "Security dependency unavailable", scrubbedRequest);
      return;
    }

    scrubbedRequest.setAttribute(TENANT_CONTEXT_ATTRIBUTE, principal.context());
    scrubbedRequest.setAttribute(PERMISSIONS_ATTRIBUTE, principal.permissions());
    if (principal.dataScope() != null) {
      scrubbedRequest.setAttribute(DATA_SCOPE_ATTRIBUTE, principal.dataScope());
    }
    if (principal.orgId() != null) {
      scrubbedRequest.setAttribute(ORG_ID_ATTRIBUTE, principal.orgId());
    }
    TenantContextHolder.set(principal.context());
    try {
      filterChain.doFilter(scrubbedRequest, response);
    } finally {
      TenantContextHolder.clear();
      scrubbedRequest.removeAttribute(TENANT_CONTEXT_ATTRIBUTE);
      scrubbedRequest.removeAttribute(PERMISSIONS_ATTRIBUTE);
      scrubbedRequest.removeAttribute(DATA_SCOPE_ATTRIBUTE);
      scrubbedRequest.removeAttribute(ORG_ID_ATTRIBUTE);
    }
  }

  private boolean requiresTenantJwt(String appPath, String rawUri) {
    // Any null path, percent-encoding, traversal, or duplicate slash fails closed.
    if (appPath == null || rawUri == null
        || rawUri.contains("%") || rawUri.contains("//")
        || rawUri.contains("..") || rawUri.contains("\\")
        || appPath.contains("..") || appPath.contains("\\")) {
      return true;
    }
    if (!appPath.startsWith(protectedPathPrefix)) {
      return false;
    }
    return !exactPublicPaths.contains(appPath);
  }

  private record VerifiedPrincipal(TenantContext context, Set<String> permissions, String dataScope, Long orgId) {
  }

  private VerifiedPrincipal authenticate(HttpServletRequest request) {
    String token = extractSingleBearerToken(request);
    long selectedTenantId = extractSinglePositiveTenantId(request);

    Jwt jwt;
    try {
      jwt = jwtDecoder.decode(token);
    } catch (JwtException ex) {
      throw invalidContext();
    }
    if (jwt == null || !REQUIRED_ALG.equals(jwt.getHeaders().get("alg"))) {
      throw invalidContext();
    }
    Map<String, Object> claims = jwt.getClaims();
    if (claims == null) {
      throw invalidContext();
    }
    Object rawIssuer = claims.get("iss");
    if (!(rawIssuer instanceof String || rawIssuer instanceof URL)
        || !expectedIssuer.equals(rawIssuer.toString())) {
      throw invalidContext();
    }
    if (!hasExpectedAudience(claims.get("aud"), expectedAudience)) {
      throw invalidContext();
    }
    Instant now = clock.instant();
    Instant expiresAt = claims.containsKey("exp")
        ? requiredInstant(claims.get("exp"))
        : jwt.getExpiresAt();
    if (expiresAt == null || !expiresAt.isAfter(now)) {
      throw invalidContext();
    }
    if (claims.containsKey("nbf")) {
      Instant notBefore = requiredInstant(claims.get("nbf"));
      if (notBefore.isAfter(now)) {
        throw invalidContext();
      }
    }
    if (claims.containsKey("iat")) {
      Instant issuedAt = requiredInstant(claims.get("iat"));
      if (issuedAt.isAfter(now)) {
        throw invalidContext();
      }
    }

    long userId = parsePositiveStringId(claims.get("sub"));
    long tokenTenantId = parsePositiveClaimId(claims.get("tenantId"));
    long membershipId = parsePositiveClaimId(claims.get("membershipId"));

    if (tokenTenantId != selectedTenantId) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    Set<String> permissions = extractStringSet(claims.get("permissions"));
    String dataScope = (claims.get("dataScope") instanceof String ds && !ds.isBlank()) ? ds.trim() : null;
    Long orgId = extractOptionalPositiveId(claims.get("orgId"));
    return new VerifiedPrincipal(new TenantContext(selectedTenantId, membershipId, userId), permissions, dataScope, orgId);
  }

  private static Set<String> extractStringSet(Object raw) {
    if (!(raw instanceof Collection<?> col)) {
      return Set.of();
    }
    Set<String> set = new LinkedHashSet<>();
    for (Object item : col) {
      if (item instanceof String s && !s.isBlank()) {
        set.add(s.trim());
      }
    }
    return Set.copyOf(set);
  }

  private static Long extractOptionalPositiveId(Object raw) {
    if (raw instanceof Long number && number > 0) {
      return number;
    }
    if (raw instanceof Integer number && number > 0) {
      return number.longValue();
    }
    if (raw instanceof String text && text.matches("[1-9][0-9]*")) {
      try {
        return Long.parseLong(text);
      } catch (NumberFormatException ignored) {
        return null;
      }
    }
    return null;
  }

  private static String extractSingleBearerToken(HttpServletRequest request) {
    List<String> values = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
    if (values.size() != 1) {
      throw invalidContext();
    }
    String header = values.get(0);
    if (header == null || !header.startsWith("Bearer ")) {
      throw invalidContext();
    }
    String token = header.substring("Bearer ".length());
    if (token.isEmpty() || token.length() > MAX_TOKEN_LENGTH) {
      throw invalidContext();
    }
    for (int i = 0; i < token.length(); i++) {
      char ch = token.charAt(i);
      if (ch < 0x21 || ch > 0x7E) {
        throw invalidContext();
      }
    }
    return token;
  }

  private static long extractSinglePositiveTenantId(HttpServletRequest request) {
    List<String> values = Collections.list(request.getHeaders(TENANT_ID_HEADER));
    if (values.size() != 1) {
      throw invalidContext();
    }
    String raw = values.get(0);
    if (raw == null || !raw.matches("[1-9][0-9]*")) {
      throw invalidContext();
    }
    try {
      long id = Long.parseLong(raw);
      if (id <= 0) {
        throw invalidContext();
      }
      return id;
    } catch (NumberFormatException ex) {
      throw invalidContext();
    }
  }

  private static boolean hasExpectedAudience(Object rawAud, String expectedAudience) {
    if (rawAud instanceof String single) {
      return expectedAudience.equals(single);
    }
    if (rawAud instanceof Collection<?> list) {
      for (Object item : list) {
        if (item instanceof String text && expectedAudience.equals(text)) {
          return true;
        }
      }
    }
    return false;
  }

  private static Instant requiredInstant(Object rawClaim) {
    if (rawClaim instanceof Instant instant) {
      return instant;
    }
    throw invalidContext();
  }

  private static long parsePositiveStringId(Object raw) {
    if (!(raw instanceof String text) || !text.matches("[1-9][0-9]*")) {
      throw invalidContext();
    }
    try {
      long value = Long.parseLong(text);
      if (value <= 0) {
        throw invalidContext();
      }
      return value;
    } catch (NumberFormatException ex) {
      throw invalidContext();
    }
  }

  private static long parsePositiveClaimId(Object raw) {
    if (raw instanceof Long number && number > 0) {
      return number;
    }
    if (raw instanceof Integer number && number > 0) {
      return number.longValue();
    }
    if (raw instanceof String text) {
      return parsePositiveStringId(text);
    }
    throw invalidContext();
  }

  private static BusinessException invalidContext() {
    return new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
  }

  private void writeError(
      HttpServletResponse response, int status, String code, String message, HttpServletRequest request)
      throws IOException {
    String traceHeader = request.getHeader("X-Trace-Id");
    String traceId = (traceHeader != null && !traceHeader.isBlank()) ? traceHeader.trim() : UUID.randomUUID().toString();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("message", message);
    body.put("traceId", traceId);
    response.setStatus(status);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.getWriter().write(objectMapper.writeValueAsString(body));
  }

  private static final class ScrubbedIdentityRequestWrapper extends HttpServletRequestWrapper {

    private ScrubbedIdentityRequestWrapper(HttpServletRequest request) {
      super(request);
    }

    @Override
    public String getHeader(String name) {
      return isSpoofableHeader(name) ? null : super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
      return isSpoofableHeader(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
    }

    @Override
    public Enumeration<String> getHeaderNames() {
      List<String> kept = Collections.list(super.getHeaderNames()).stream()
          .filter(h -> !isSpoofableHeader(h))
          .toList();
      return Collections.enumeration(kept);
    }

    private static boolean isSpoofableHeader(String name) {
      if (name == null) {
        return false;
      }
      String lower = name.toLowerCase(Locale.ROOT);
      return "x-user-id".equals(lower)
          || "x-membership-id".equals(lower)
          || lower.startsWith("x-alop-");
    }
  }
}
