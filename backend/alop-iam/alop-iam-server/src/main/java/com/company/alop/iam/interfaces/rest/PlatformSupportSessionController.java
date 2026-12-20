package com.company.alop.iam.interfaces.rest;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.iam.application.service.PlatformAuthorizationDecision;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import com.company.alop.iam.application.service.SupportSessionStore;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Time-boxed platform support session endpoints backed durably by {@link SupportSessionStore}. */
@RestController
@RequestMapping("/api/platform/v1")
public class PlatformSupportSessionController {

  public static final String SUPPORT_SESSION_PERMISSION = "platform:support-session:create";

  private final ObjectProvider<PlatformAuthorizationService> platformAuthProvider;
  private final ObjectProvider<SupportSessionStore> sessionStoreProvider;
  private final ObjectProvider<DataSource> dataSourceProvider;
  private final ObjectProvider<JdbcAuditLogWriter> auditLogWriterProvider;
  private final Clock clock = Clock.systemUTC();

  public PlatformSupportSessionController(
      ObjectProvider<PlatformAuthorizationService> platformAuthProvider,
      ObjectProvider<SupportSessionStore> sessionStoreProvider) {
    this(platformAuthProvider, sessionStoreProvider, null, null);
  }

  @Autowired
  public PlatformSupportSessionController(
      ObjectProvider<PlatformAuthorizationService> platformAuthProvider,
      ObjectProvider<SupportSessionStore> sessionStoreProvider,
      ObjectProvider<DataSource> dataSourceProvider,
      ObjectProvider<JdbcAuditLogWriter> auditLogWriterProvider) {
    this.platformAuthProvider = platformAuthProvider;
    this.sessionStoreProvider = sessionStoreProvider;
    this.dataSourceProvider = dataSourceProvider;
    this.auditLogWriterProvider = auditLogWriterProvider;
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
    SupportSessionStore store = sessionStoreProvider.getIfAvailable();
    if (authService == null || store == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "IAM_UNAVAILABLE", "message", "Platform support session store unavailable", "traceId", tid));
    }
    try {
      PlatformAuthorizationDecision decision = authService.authorize(token, SUPPORT_SESSION_PERMISSION);
      SupportSessionStore.StoredSupportSession saved = store.create(
          decision.userId(), req.tenantId(), req.reason().trim(), req.scope(), req.expiresAt());
      appendSupportAudit(
          req.tenantId(), decision.userId(), parseSessionId(saved.sessionId()),
          "SUPPORT_SESSION_CREATED",
          "{\"status\":\"ACTIVE\",\"scope\":\"" + safeJson(saved.scope()) + "\"}",
          req.reason().trim(), tid, now);
      SupportSessionView view = new SupportSessionView(
          saved.sessionId(), saved.tenantId(), saved.staffUserId(), saved.status(),
          saved.reason(), saved.scope(), saved.expiresAt(), saved.createdAt());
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

  @PostMapping("/support-sessions/{sessionId}/revoke")
  public ResponseEntity<Map<String, Object>> revokeSupportSession(
      @RequestHeader(value = "Authorization", required = false) String authorization,
      @PathVariable("sessionId") String sessionId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    String token = extractBearerToken(authorization);
    if (token == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(Map.of("code", CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "message", "Unauthorized", "traceId", tid));
    }
    PlatformAuthorizationService authService = platformAuthProvider.getIfAvailable();
    SupportSessionStore store = sessionStoreProvider.getIfAvailable();
    if (authService == null || store == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "IAM_UNAVAILABLE", "message", "Platform support session store unavailable", "traceId", tid));
    }
    try {
      PlatformAuthorizationDecision decision = authService.authorize(token, SUPPORT_SESSION_PERMISSION);
      boolean revoked = store.revoke(sessionId);
      if (!revoked) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "SUPPORT_SESSION_NOT_FOUND", "message", "Support session not active or not found", "traceId", tid));
      }
      appendSupportAudit(
          0L, decision.userId(), parseSessionId(sessionId),
          "SUPPORT_SESSION_REVOKED", "{\"status\":\"REVOKED\"}", "Support session revoked", tid, clock.instant());
      return ResponseEntity.ok(Map.of(
          "code", "0", "message", "success", "traceId", tid,
          "data", Map.of("sessionId", sessionId, "status", "REVOKED")));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "IAM_UNAVAILABLE", "message", "Platform support unavailable", "traceId", tid));
    }
  }

  private void appendSupportAudit(
      long tenantId, long operatorId, long sessionId, String action, String afterJson, String reason,
      String traceId, Instant now) throws SQLException {
    DataSource ds = dataSourceProvider == null ? null : dataSourceProvider.getIfAvailable();
    JdbcAuditLogWriter writer = auditLogWriterProvider == null ? null : auditLogWriterProvider.getIfAvailable();
    if (ds != null && writer != null) {
      writer.append(ds, new AuditLogEntry(
          tenantId, operatorId, sessionId > 0 ? sessionId : null, "SUPPORT_SESSION", sessionId,
          action, null, afterJson, reason, null, null, traceId, now));
    }
  }

  private static long parseSessionId(String raw) {
    try {
      return raw == null ? 0L : Long.parseLong(raw.trim());
    } catch (NumberFormatException ex) {
      return 0L;
    }
  }

  private static String safeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static String extractBearerToken(String authorization) {
    if (authorization == null || !authorization.startsWith("Bearer ")) return null;
    String token = authorization.substring("Bearer ".length()).trim();
    return token.isEmpty() ? null : token;
  }
}
