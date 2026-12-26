package cc.ivera.alop.tenant.interfaces.internal;

import cc.ivera.alop.tenant.infrastructure.persistence.repository.JdbcSupportSessionRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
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

  public record SupportSessionResponse(
      String sessionId, long tenantId, long platformUserId, String status, String reason,
      String permissionsJson, String expireTime, String createdAt, String code, String message) {
    static SupportSessionResponse error(String code, String message) {
      return new SupportSessionResponse(null, 0, 0, null, null, null, null, null, code, message);
    }
  }

  public record RevokeSessionResponse(String sessionId, String status, String code, String message) {
    static RevokeSessionResponse error(String code, String message) {
      return new RevokeSessionResponse(null, null, code, message);
    }
  }

  @PostMapping
  public ResponseEntity<SupportSessionResponse> create(
      @RequestHeader(value = INTERNAL_TOKEN_HEADER, required = false) String token,
      @RequestBody(required = false) CreateRequest req) {
    ResponseEntity<SupportSessionResponse> denied = checkToken(token, SupportSessionResponse::error);
    if (denied != null) {
      return denied;
    }
    Instant now = clock.instant();
    if (req == null || req.platformUserId() <= 0 || req.tenantId() <= 0
        || req.reason() == null || req.reason().isBlank()
        || req.expireTime() == null || !req.expireTime().isAfter(now)) {
      return ResponseEntity.badRequest()
          .body(SupportSessionResponse.error("INVALID_REQUEST", "Valid platformUserId, tenantId, reason, future expireTime required"));
    }
    try {
      var saved = repository.create(
          req.platformUserId(), req.tenantId(), req.reason().trim(), req.permissionsJson(), now, req.expireTime());
      return ResponseEntity.ok(new SupportSessionResponse(
          Long.toString(saved.id()),
          saved.tenantId(),
          saved.platformUserId(),
          saved.status(),
          saved.reason(),
          saved.permissionsJson(),
          saved.expireTime().toString(),
          saved.createdAt().toString(),
          null,
          null));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(SupportSessionResponse.error("TENANT_UNAVAILABLE", "Support session persistence unavailable"));
    }
  }

  @PostMapping("/{sessionId}/revoke")
  public ResponseEntity<RevokeSessionResponse> revoke(
      @RequestHeader(value = INTERNAL_TOKEN_HEADER, required = false) String token,
      @PathVariable("sessionId") String sessionId) {
    ResponseEntity<RevokeSessionResponse> denied = checkToken(token, RevokeSessionResponse::error);
    if (denied != null) {
      return denied;
    }
    if (sessionId == null || !sessionId.matches("[1-9][0-9]*")) {
      return ResponseEntity.badRequest()
          .body(RevokeSessionResponse.error("INVALID_REQUEST", "sessionId must be a positive numeric ID"));
    }
    long id = Long.parseLong(sessionId);
    try {
      boolean revoked = repository.revoke(id);
      if (!revoked) {
        return repository.findById(id).isEmpty()
            ? ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(RevokeSessionResponse.error("SUPPORT_SESSION_NOT_FOUND", "Support session not found"))
            : ResponseEntity.status(HttpStatus.CONFLICT)
                .body(RevokeSessionResponse.error("SUPPORT_SESSION_NOT_ACTIVE", "Support session is not active"));
      }
      return ResponseEntity.ok(new RevokeSessionResponse(sessionId, "REVOKED", null, null));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(RevokeSessionResponse.error("TENANT_UNAVAILABLE", "Support session revocation unavailable"));
    }
  }

  private <T> ResponseEntity<T> checkToken(
      String token, java.util.function.BiFunction<String, String, T> errorFactory) {
    if (internalAuthToken.isEmpty()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(errorFactory.apply("INTERNAL_AUTH_NOT_CONFIGURED", "Internal auth token is not configured"));
    }
    if (token == null || !MessageDigest.isEqual(
        internalAuthToken.getBytes(StandardCharsets.UTF_8),
        token.trim().getBytes(StandardCharsets.UTF_8))) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(errorFactory.apply("INTERNAL_ACCESS_DENIED", "Invalid internal auth token"));
    }
    return null;
  }
}
