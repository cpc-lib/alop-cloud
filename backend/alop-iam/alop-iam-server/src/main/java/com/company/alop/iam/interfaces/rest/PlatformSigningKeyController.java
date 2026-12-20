package com.company.alop.iam.interfaces.rest;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.iam.application.service.IamSigningKeyRecord;
import com.company.alop.iam.application.service.IamSigningKeyService;
import com.company.alop.iam.application.service.PlatformAuthorizationDecision;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Audited platform endpoints for optimistic-CAS RSA signing key rotation and retirement.
 * Uses exact paths compatible with {@code alop-iam} {@code public-paths} and authenticates
 * via {@link PlatformAuthorizationService}. Reuses frozen {@code platform:tenant:suspend}
 * by default until a dedicated key-rotation permission is added to the frozen catalog.
 */
@RestController
@RequestMapping("/api/platform/v1/signing-keys")
public class PlatformSigningKeyController {

  private final ObjectProvider<PlatformAuthorizationService> platformAuthProvider;
  private final ObjectProvider<IamSigningKeyService> signingKeyServiceProvider;
  private final ObjectProvider<DataSource> dataSourceProvider;
  private final ObjectProvider<JdbcAuditLogWriter> auditLogWriterProvider;
  private final String requiredPermission;

  public PlatformSigningKeyController(
      ObjectProvider<PlatformAuthorizationService> platformAuthProvider,
      ObjectProvider<IamSigningKeyService> signingKeyServiceProvider,
      ObjectProvider<DataSource> dataSourceProvider,
      ObjectProvider<JdbcAuditLogWriter> auditLogWriterProvider) {
    this(platformAuthProvider, signingKeyServiceProvider, dataSourceProvider, auditLogWriterProvider,
        "platform:tenant:suspend");
  }

  @Autowired
  public PlatformSigningKeyController(
      ObjectProvider<PlatformAuthorizationService> platformAuthProvider,
      ObjectProvider<IamSigningKeyService> signingKeyServiceProvider,
      ObjectProvider<DataSource> dataSourceProvider,
      ObjectProvider<JdbcAuditLogWriter> auditLogWriterProvider,
      @Value("${alop.security.auth.key-rotation-permission:platform:tenant:suspend}") String requiredPermission) {
    this.platformAuthProvider = platformAuthProvider;
    this.signingKeyServiceProvider = signingKeyServiceProvider;
    this.dataSourceProvider = dataSourceProvider;
    this.auditLogWriterProvider = auditLogWriterProvider;
    this.requiredPermission = (requiredPermission == null || requiredPermission.isBlank())
        ? "platform:tenant:suspend"
        : requiredPermission.trim();
  }

  public record RotateKeyRequest(String newKid, String reason) {
  }

  public record RetireKeyRequest(String kid, String reason) {
  }

  @PostMapping("/rotate")
  public ResponseEntity<Map<String, Object>> rotate(
      @RequestHeader(value = "Authorization", required = false) String authorization,
      @RequestBody(required = false) RotateKeyRequest req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    String token = extractBearerToken(authorization);
    if (token == null) {
      return error(HttpStatus.UNAUTHORIZED, CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid);
    }
    if (req == null || req.reason() == null || req.reason().isBlank() || req.reason().length() > 512) {
      return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "reason (1..512 chars) is required", tid);
    }
    PlatformAuthorizationService authService = platformAuthProvider.getIfAvailable();
    IamSigningKeyService keyService = signingKeyServiceProvider.getIfAvailable();
    if (authService == null || keyService == null) {
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "Signing key service unavailable", tid);
    }
    try {
      PlatformAuthorizationDecision decision = authService.authorize(token, requiredPermission);
      IamSigningKeyRecord created = keyService.rotateActiveKey(req.newKid());
      appendAudit(
          decision.userId(),
          "SIGNING_KEY_ROTATED",
          null,
          "{\"kid\":\"" + safeJson(created.kid()) + "\",\"algorithm\":\"" + safeJson(created.algorithm()) + "\",\"status\":\"ACTIVE\"}",
          req.reason().trim(),
          tid);
      Map<String, Object> data = new LinkedHashMap<>();
      data.put("kid", created.kid());
      data.put("algorithm", created.algorithm());
      data.put("status", created.status());
      data.put("createdAt", created.createdAt());
      return ResponseEntity.ok(envelope("0", "success", tid, data));
    } catch (BusinessException ex) {
      return error(HttpStatus.valueOf(ex.error().httpStatus()), ex.error().code(), ex.getMessage(), tid);
    } catch (IllegalArgumentException ex) {
      return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", ex.getMessage(), tid);
    } catch (IllegalStateException ex) {
      return error(HttpStatus.CONFLICT, "KEY_ROTATION_CONFLICT", ex.getMessage(), tid);
    } catch (SQLException | RuntimeException ex) {
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "Signing key rotation unavailable", tid);
    }
  }

  @PostMapping("/retire")
  public ResponseEntity<Map<String, Object>> retire(
      @RequestHeader(value = "Authorization", required = false) String authorization,
      @RequestBody(required = false) RetireKeyRequest req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    String token = extractBearerToken(authorization);
    if (token == null) {
      return error(HttpStatus.UNAUTHORIZED, CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid);
    }
    if (req == null || req.kid() == null || req.kid().isBlank() || req.kid().length() > 64
        || req.reason() == null || req.reason().isBlank() || req.reason().length() > 512) {
      return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "kid and reason (1..512 chars) are required", tid);
    }
    PlatformAuthorizationService authService = platformAuthProvider.getIfAvailable();
    IamSigningKeyService keyService = signingKeyServiceProvider.getIfAvailable();
    if (authService == null || keyService == null) {
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "Signing key service unavailable", tid);
    }
    String kid = req.kid().trim();
    try {
      PlatformAuthorizationDecision decision = authService.authorize(token, requiredPermission);
      keyService.retireKey(kid);
      appendAudit(
          decision.userId(),
          "SIGNING_KEY_RETIRED",
          "{\"kid\":\"" + safeJson(kid) + "\",\"status\":\"VERIFY_ONLY\"}",
          "{\"kid\":\"" + safeJson(kid) + "\",\"status\":\"RETIRED\"}",
          req.reason().trim(),
          tid);
      return ResponseEntity.ok(envelope("0", "success", tid, Map.of("kid", kid, "status", "RETIRED")));
    } catch (BusinessException ex) {
      return error(HttpStatus.valueOf(ex.error().httpStatus()), ex.error().code(), ex.getMessage(), tid);
    } catch (IllegalArgumentException ex) {
      return error(HttpStatus.NOT_FOUND, "SIGNING_KEY_NOT_FOUND", ex.getMessage(), tid);
    } catch (IllegalStateException ex) {
      return error(HttpStatus.CONFLICT, "KEY_RETIRE_CONFLICT", ex.getMessage(), tid);
    } catch (SQLException | RuntimeException ex) {
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "Signing key retirement unavailable", tid);
    }
  }

  private void appendAudit(
      long operatorId, String action, String beforeJson, String afterJson, String reason, String traceId)
      throws SQLException {
    DataSource ds = dataSourceProvider == null ? null : dataSourceProvider.getIfAvailable();
    JdbcAuditLogWriter writer = auditLogWriterProvider == null ? null : auditLogWriterProvider.getIfAvailable();
    if (ds != null && writer != null) {
      writer.append(ds, AuditLogEntry.simple(
          0L, operatorId, "SIGNING_KEY", 0L, action, beforeJson, afterJson, reason, traceId, Instant.now()));
    }
  }

  private static String safeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static String extractBearerToken(String authorization) {
    if (authorization == null || !authorization.startsWith("Bearer ")) {
      return null;
    }
    String token = authorization.substring("Bearer ".length()).trim();
    return token.isEmpty() ? null : token;
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }

  private static ResponseEntity<Map<String, Object>> error(
      HttpStatus status, String code, String message, String traceId) {
    return ResponseEntity.status(status).body(envelope(code, message, traceId, null));
  }

  private static Map<String, Object> envelope(String code, String message, String traceId, Object data) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("message", message);
    body.put("traceId", traceId);
    if (data != null) {
      body.put("data", data);
    }
    return body;
  }
}
