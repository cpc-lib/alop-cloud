package com.company.alop.tenant.interfaces.internal;

import com.company.alop.tenant.infrastructure.persistence.repository.JdbcSupportSessionRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal mTLS + token-guarded endpoints persisting platform support sessions in {@code alop_tenant.support_session}.
 */
@RestController
@RequestMapping("/internal/tenant/v1/support-sessions")
public class SupportSessionInternalController {

  public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

  private final JdbcSupportSessionRepository repository;
  private final String internalAuthToken;
  private final Clock clock;

  @Autowired
  public SupportSessionInternalController(
      JdbcSupportSessionRepository repository,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this(repository, internalAuthToken, Clock.systemUTC());
  }

  SupportSessionInternalController(
      JdbcSupportSessionRepository repository, String internalAuthToken, Clock clock) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record CreateRequest(
      long platformUserId, long tenantId, String reason, String permissionsJson, Instant expireTime) {}

  @PostMapping
  public ResponseEntity<Map<String, Object>> create(
      @RequestHeader(value = INTERNAL_TOKEN_HEADER, required = false) String token,
      @RequestBody(required = false) CreateRequest req) {
    ResponseEntity<Map<String, Object>> denied = checkToken(token);
    if (denied != null) {
      return denied;
    }
    Instant now = clock.instant();
    if (req == null || req.platformUserId() <= 0 || req.tenantId() <= 0
        || req.reason() == null || req.reason().isBlank()
        || req.expireTime() == null || !req.expireTime().isAfter(now)) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_REQUEST", "message", "Valid platformUserId, tenantId, reason, future expireTime required"));
    }
    try {
      var saved = repository.create(
          req.platformUserId(), req.tenantId(), req.reason().trim(), req.permissionsJson(), now, req.expireTime());
      return ResponseEntity.ok(Map.of(
          "sessionId", Long.toString(saved.id()),
          "tenantId", saved.tenantId(),
          "platformUserId", saved.platformUserId(),
          "status", saved.status(),
          "reason", saved.reason(),
          "permissionsJson", saved.permissionsJson(),
          "expireTime", saved.expireTime().toString(),
          "createdAt", saved.createdAt().toString()));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "TENANT_UNAVAILABLE", "message", "Support session persistence unavailable"));
    }
  }

  @PostMapping("/{sessionId}/revoke")
  public ResponseEntity<Map<String, Object>> revoke(
      @RequestHeader(value = INTERNAL_TOKEN_HEADER, required = false) String token,
      @PathVariable("sessionId") String sessionId) {
    ResponseEntity<Map<String, Object>> denied = checkToken(token);
    if (denied != null) {
      return denied;
    }
    if (sessionId == null || !sessionId.matches("[1-9][0-9]*")) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_REQUEST", "message", "sessionId must be a positive numeric ID"));
    }
    long id = Long.parseLong(sessionId);
    try {
      boolean revoked = repository.revoke(id);
      if (!revoked) {
        return repository.findById(id).isEmpty()
            ? ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("code", "SUPPORT_SESSION_NOT_FOUND", "message", "Support session not found"))
            : ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("code", "SUPPORT_SESSION_NOT_ACTIVE", "message", "Support session is not active"));
      }
      return ResponseEntity.ok(Map.of("sessionId", sessionId, "status", "REVOKED"));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "TENANT_UNAVAILABLE", "message", "Support session revocation unavailable"));
    }
  }

  private ResponseEntity<Map<String, Object>> checkToken(String token) {
    if (internalAuthToken.isEmpty()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INTERNAL_AUTH_NOT_CONFIGURED", "message", "Internal auth token is not configured"));
    }
    if (token == null || !MessageDigest.isEqual(
        internalAuthToken.getBytes(StandardCharsets.UTF_8),
        token.trim().getBytes(StandardCharsets.UTF_8))) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(Map.of("code", "INTERNAL_ACCESS_DENIED", "message", "Invalid internal auth token"));
    }
    return null;
  }
}
