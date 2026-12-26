package cc.ivera.alop.iam.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.iam.application.service.AuthRepository;
import cc.ivera.alop.iam.application.service.AuthService;
import cc.ivera.alop.iam.application.service.AuthSession;
import cc.ivera.alop.iam.application.service.AuthSessionStore;
import cc.ivera.alop.iam.application.service.JwtTokenIssuer;
import cc.ivera.alop.iam.application.service.MiniAppOAuthPort;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcMembershipProfileRepository;
import java.sql.SQLException;
import java.util.List;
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

  public record AppMeFallback(long userId, long tenantId) {}
  public record UpdateAppProfileResponse(long userId, long tenantId, String displayName) {}

  @PostMapping("/auth/login")
  public ResponseEntity<ApiEnvelope<AuthService.LoginResult>> login(
      @RequestBody(required = false) AppLoginReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    if (req == null || ((req.code() == null || req.code().isBlank())
        && (req.account() == null || req.account().isBlank()))) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_REQUEST", "code or account is required", tid));
    }
    AuthService authService = authServiceProvider.getIfAvailable();
    try {
      if (req.account() != null && !req.account().isBlank()) {
        if (req.password() == null || req.password().isBlank()) {
          return ResponseEntity.badRequest()
              .body(ApiEnvelope.error("INVALID_REQUEST", "password is required", tid));
        }
        if (authService == null) {
          return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
              .body(ApiEnvelope.error("IAM_UNAVAILABLE", "App portal auth dependency unavailable", tid));
        }
        AuthService.LoginResult loginResult = authService.login(req.account(), req.password(), req.tenantCode());
        return ResponseEntity.ok(ApiEnvelope.ok(loginResult, tid));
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
            .body(ApiEnvelope.error("IAM_UNAVAILABLE", "App portal auth dependency unavailable", tid));
      }
      AuthService.LoginResult loginResult = authService.loginWithOAuthIdentity(identity, req.tenantCode());
      return ResponseEntity.ok(ApiEnvelope.ok(loginResult, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("IAM_UNAVAILABLE", "App auth dependency unavailable", tid));
    }
  }

  @GetMapping("/me")
  public ResponseEntity<ApiEnvelope<Object>> me(
      @RequestHeader HttpHeaders headers,
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    String token = extractSingleBearerToken(headers);
    AuthService authService = authServiceProvider.getIfAvailable();
    if (token != null && authService != null) {
      try {
        return ResponseEntity.ok(ApiEnvelope.ok(authService.currentUser(token), tid));
      } catch (BusinessException ex) {
        return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
            .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
      } catch (SQLException | RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(ApiEnvelope.error("IAM_UNAVAILABLE", "App auth dependency unavailable", tid));
      }
    }
    if (actor == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(ApiEnvelope.error(CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid));
    }
    return ResponseEntity.ok(ApiEnvelope.ok(new AppMeFallback(actor.userId(), actor.tenantId()), tid));
  }

  @PutMapping("/me/profile")
  public ResponseEntity<ApiEnvelope<UpdateAppProfileResponse>> updateMe(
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
            .body(ApiEnvelope.error(CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid));
      }
      if (ds != null && req != null && req.displayName() != null && !req.displayName().isBlank()) {
        new JdbcMembershipProfileRepository(ds)
            .updateDisplayName(tenantId, userId, req.displayName().trim());
      }
      return ResponseEntity.ok(ApiEnvelope.ok(new UpdateAppProfileResponse(
          userId,
          tenantId,
          req != null && req.displayName() != null ? req.displayName().trim() : ""), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("IAM_UNAVAILABLE", "App profile update unavailable", tid));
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
}
