package com.company.alop.iam.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.iam.application.service.AuthRepository;
import com.company.alop.iam.application.service.AuthService;
import com.company.alop.iam.application.service.AuthSession;
import com.company.alop.iam.application.service.AuthSessionStore;
import com.company.alop.iam.application.service.JwtTokenIssuer;
import com.company.alop.iam.application.service.MiniAppOAuthPort;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Customer-facing app-portal authentication & profile endpoints (/api/app/v1/{auth/login,me,me/profile}). */
@RestController
@RequestMapping("/api/app/v1")
public class AppAuthV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final ObjectProvider<AuthService> authServiceProvider;
  private final ObjectProvider<AuthRepository> authRepositoryProvider;
  private final ObjectProvider<JwtTokenIssuer> tokenIssuerProvider;
  private final ObjectProvider<AuthSessionStore> sessionStoreProvider;
  private final ObjectProvider<DataSource> dataSourceProvider;
  private final ObjectProvider<MiniAppOAuthPort> oauthPortProvider;

  public AppAuthV1Controller(
      ObjectProvider<AuthService> authServiceProvider,
      ObjectProvider<AuthRepository> authRepositoryProvider,
      ObjectProvider<JwtTokenIssuer> tokenIssuerProvider,
      ObjectProvider<AuthSessionStore> sessionStoreProvider,
      ObjectProvider<DataSource> dataSourceProvider) {
    this(authServiceProvider, authRepositoryProvider, tokenIssuerProvider, sessionStoreProvider,
        dataSourceProvider, null);
  }

  @Autowired
  public AppAuthV1Controller(
      ObjectProvider<AuthService> authServiceProvider,
      ObjectProvider<AuthRepository> authRepositoryProvider,
      ObjectProvider<JwtTokenIssuer> tokenIssuerProvider,
      ObjectProvider<AuthSessionStore> sessionStoreProvider,
      ObjectProvider<DataSource> dataSourceProvider,
      ObjectProvider<MiniAppOAuthPort> oauthPortProvider) {
    this.authServiceProvider = authServiceProvider;
    this.authRepositoryProvider = authRepositoryProvider;
    this.tokenIssuerProvider = tokenIssuerProvider;
    this.sessionStoreProvider = sessionStoreProvider;
    this.dataSourceProvider = dataSourceProvider;
    this.oauthPortProvider = oauthPortProvider;
  }

  public record AppLoginReq(
      String code, String encryptedData, String iv, String tenantCode,
      String account, String password) {}

  public record UpdateAppProfileReq(String displayName, String phone, String email, String avatarUrl) {}

  @PostMapping("/auth/login")
  public ResponseEntity<Map<String, Object>> login(
      @RequestBody(required = false) AppLoginReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    if (req == null || ((req.code() == null || req.code().isBlank())
        && (req.account() == null || req.account().isBlank()))) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_REQUEST", "message", "code or account is required", "traceId", tid));
    }
    AuthService authService = authServiceProvider.getIfAvailable();
    try {
      if (req.account() != null && !req.account().isBlank()) {
        if (req.password() == null || req.password().isBlank()) {
          return ResponseEntity.badRequest()
              .body(Map.of("code", "INVALID_REQUEST", "message", "password is required", "traceId", tid));
        }
        if (authService == null) {
          return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
              .body(Map.of("code", "IAM_UNAVAILABLE", "message", "App portal auth dependency unavailable", "traceId", tid));
        }
        AuthService.LoginResult loginResult = authService.login(req.account(), req.password(), req.tenantCode());
        return ResponseEntity.ok(envelope("0", "success", tid, loginResult));
      }
      // Exchange external mini-program code via pluggable MiniAppOAuthPort (defaults fail-closed 501).
      MiniAppOAuthPort oauthPort = oauthPortProvider == null
          ? MiniAppOAuthPort.unconfigured()
          : oauthPortProvider.getIfAvailable(MiniAppOAuthPort::unconfigured);
      MiniAppOAuthPort.VerifiedExternalIdentity identity = oauthPort.exchangeCode(
          new MiniAppOAuthPort.ExchangeRequest(
              req.code().trim(), req.encryptedData(), req.iv(), req.tenantCode()));
      if (authService == null) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of("code", "IAM_UNAVAILABLE", "message", "App portal auth dependency unavailable", "traceId", tid));
      }
      AuthService.LoginResult loginResult = authService.loginWithOAuthIdentity(identity, req.tenantCode());
      return ResponseEntity.ok(envelope("0", "success", tid, loginResult));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "IAM_UNAVAILABLE", "message", "App auth dependency unavailable", "traceId", tid));
    }
  }

  @GetMapping("/me")
  public ResponseEntity<Map<String, Object>> me(
      @RequestHeader HttpHeaders headers,
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    String token = extractSingleBearerToken(headers);
    AuthService authService = authServiceProvider.getIfAvailable();
    if (token != null && authService != null) {
      try {
        return ResponseEntity.ok(envelope("0", "success", tid, authService.currentUser(token)));
      } catch (BusinessException ex) {
        return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
            .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
      } catch (SQLException | RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of("code", "IAM_UNAVAILABLE", "message", "App auth dependency unavailable", "traceId", tid));
      }
    }
    if (actor == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(Map.of("code", CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "message", "Unauthorized", "traceId", tid));
    }
    return ResponseEntity.ok(envelope("0", "success", tid, Map.of(
        "userId", actor.userId(), "tenantId", actor.tenantId())));
  }

  @PutMapping("/me/profile")
  public ResponseEntity<Map<String, Object>> updateMe(
      @RequestHeader HttpHeaders headers,
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestBody(required = false) UpdateAppProfileReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    DataSource ds = dataSourceProvider.getIfAvailable();
    AuthService authService = authServiceProvider.getIfAvailable();
    String token = extractSingleBearerToken(headers);
    long userId;
    long tenantId;
    try {
      if (token != null && authService != null) {
        AuthService.CurrentUserResult cu = authService.currentUser(token);
        userId = cu.userId();
        tenantId = cu.memberships().stream()
            .filter(AuthService.MembershipView::isDefault)
            .map(AuthService.MembershipView::tenantId)
            .findFirst()
            .orElse(cu.memberships().get(0).tenantId());
      } else if (actor != null) {
        userId = actor.userId();
        tenantId = actor.tenantId();
      } else {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(Map.of("code", CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "message", "Unauthorized", "traceId", tid));
      }
      if (ds != null && req != null && req.displayName() != null && !req.displayName().isBlank()) {
        try (Connection conn = ds.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                 "UPDATE tenant_user_membership SET display_name = ?, version = version + 1 "
                     + "WHERE tenant_id = ? AND user_id = ? AND status = 'ACTIVE'")) {
          ps.setString(1, req.displayName().trim());
          ps.setLong(2, tenantId);
          ps.setLong(3, userId);
          ps.executeUpdate();
        }
      }
      return ResponseEntity.ok(envelope("0", "success", tid, Map.of(
          "userId", userId,
          "tenantId", tenantId,
          "displayName", req != null && req.displayName() != null ? req.displayName().trim() : "")));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "IAM_UNAVAILABLE", "message", "App profile update unavailable", "traceId", tid));
    }
  }

  private static String extractSingleBearerToken(HttpHeaders headers) {
    List<String> values = headers == null ? null : headers.get(HttpHeaders.AUTHORIZATION);
    if (values == null || values.size() != 1) return null;
    String raw = values.get(0);
    if (raw == null || !raw.startsWith("Bearer ")) return null;
    String token = raw.substring("Bearer ".length()).trim();
    return token.isEmpty() ? null : token;
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }

  private static Map<String, Object> envelope(String code, String message, String traceId, Object data) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("message", message);
    body.put("traceId", traceId);
    if (data != null) body.put("data", data);
    return body;
  }
}
