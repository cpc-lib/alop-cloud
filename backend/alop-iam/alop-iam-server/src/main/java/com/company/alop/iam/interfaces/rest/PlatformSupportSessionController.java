package com.company.alop.iam.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.iam.application.service.PlatformAuthorizationDecision;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Time-boxed platform support session endpoint aligned with iam.yaml (POST /api/platform/v1/support-sessions). */
@RestController
@RequestMapping("/api/platform/v1")
public class PlatformSupportSessionController {

  public static final String SUPPORT_SESSION_PERMISSION = "platform:support-session:create";

  private final ObjectProvider<PlatformAuthorizationService> platformAuthProvider;
  private final Map<String, SupportSessionView> activeSessions = new ConcurrentHashMap<>();
  private final Clock clock = Clock.systemUTC();

  public PlatformSupportSessionController(ObjectProvider<PlatformAuthorizationService> platformAuthProvider) {
    this.platformAuthProvider = platformAuthProvider;
  }

  public record CreateSupportSessionReq(long tenantId, String reason, Instant expiresAt, String scope) {}

  public record SupportSessionView(
      String sessionId, long tenantId, long staffUserId, String status,
      String reason, String scope, Instant expiresAt, Instant createdAt) {}

  @PostMapping("/support-sessions")
  public ResponseEntity<Map<String, Object>> createSupportSession(
      @RequestHeader(value = "Authorization", required = false) String authorization,
      @RequestBody(required = false) CreateSupportSessionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    String token = extractBearerToken(authorization);
    if (token == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(Map.of("code", CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "message", "Unauthorized", "traceId", tid));
    }
    Instant now = clock.instant();
    if (req == null || req.tenantId() <= 0 || req.reason() == null || req.reason().isBlank()
        || req.expiresAt() == null || !req.expiresAt().isAfter(now)) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_REQUEST", "message", "tenantId, reason, and future expiresAt are required", "traceId", tid));
    }
    PlatformAuthorizationService authService = platformAuthProvider.getIfAvailable();
    if (authService == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "IAM_UNAVAILABLE", "message", "Platform authorization unavailable", "traceId", tid));
    }
    try {
      PlatformAuthorizationDecision decision = authService.authorize(token, SUPPORT_SESSION_PERMISSION);
      String sessionId = "sup-" + UUID.randomUUID();
      SupportSessionView view = new SupportSessionView(
          sessionId, req.tenantId(), decision.userId(), "ACTIVE",
          req.reason().trim(), req.scope(), req.expiresAt(), now);
      activeSessions.put(sessionId, view);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      body.put("data", view);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "IAM_UNAVAILABLE", "message", "Platform support unavailable", "traceId", tid));
    }
  }

  private static String extractBearerToken(String authorization) {
    if (authorization == null || !authorization.startsWith("Bearer ")) return null;
    String token = authorization.substring("Bearer ".length()).trim();
    return token.isEmpty() ? null : token;
  }
}
