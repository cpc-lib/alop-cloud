package com.company.alop.iam.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.iam.application.service.AuthService;
import com.company.alop.iam.application.service.CaptchaVerificationPort;
import com.company.alop.iam.application.service.PasswordCredentialService;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Frozen V1 IAM authentication endpoints aligned with spec/alop-v7.0/04-openapi/iam.yaml.
 */
@RestController
@RequestMapping("/api/admin/v1/auth")
public class AuthV1Controller {

  private static final Logger log = LoggerFactory.getLogger(AuthV1Controller.class);

  public static final String SESSION_COOKIE = "alop_session";
  public static final String CSRF_COOKIE = "alop_csrf";
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  private final AuthService authService;
  private final PasswordCredentialService credentialService;
  private final CaptchaVerificationPort captchaPort;
  private final boolean cookieEnabled;
  private final boolean cookieSecure;

  public AuthV1Controller(AuthService authService) {
    this(authService, (PasswordCredentialService) null, null, false, true);
  }

  public AuthV1Controller(AuthService authService, boolean cookieEnabled, boolean cookieSecure) {
    this(authService, (PasswordCredentialService) null, null, cookieEnabled, cookieSecure);
  }

  @Autowired
  public AuthV1Controller(
      AuthService authService,
      org.springframework.beans.factory.ObjectProvider<PasswordCredentialService> credentialServiceProvider,
      org.springframework.beans.factory.ObjectProvider<CaptchaVerificationPort> captchaPortProvider,
      @Value("${alop.security.auth.cookie.enabled:false}") boolean cookieEnabled,
      @Value("${alop.security.auth.cookie.secure:true}") boolean cookieSecure) {
    this(authService,
        credentialServiceProvider == null ? null : credentialServiceProvider.getIfAvailable(),
        captchaPortProvider == null ? null : captchaPortProvider.getIfAvailable(),
        cookieEnabled,
        cookieSecure);
  }

  AuthV1Controller(
      AuthService authService,
      PasswordCredentialService credentialService,
      boolean cookieEnabled,
      boolean cookieSecure) {
    this(authService, credentialService, null, cookieEnabled, cookieSecure);
  }

  AuthV1Controller(
      AuthService authService,
      PasswordCredentialService credentialService,
      CaptchaVerificationPort captchaPort,
      boolean cookieEnabled,
      boolean cookieSecure) {
    this.authService = Objects.requireNonNull(authService, "authService must not be null");
    this.credentialService = credentialService;
    this.captchaPort = captchaPort;
    this.cookieEnabled = cookieEnabled;
    this.cookieSecure = cookieSecure;
  }

  public record LoginRequest(String account, String password, String captchaToken, String tenantCode) {
  }

  public record SwitchTenantRequest(long tenantId) {
  }

  public record RefreshRequest(String refreshToken) {
  }

  public record LogoutRequest(String refreshToken) {
  }

  public record ChangePasswordRequest(String account, String currentPassword, String newPassword) {
  }

  @PostMapping("/login")
  public ResponseEntity<Map<String, Object>> login(
      @RequestBody(required = false) LoginRequest request,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    if (request == null || request.account() == null || request.account().isBlank()
        || request.account().length() > 128
        || request.password() == null || request.password().isEmpty()
        || request.password().length() > 256) {
      return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "account and password are invalid", tid);
    }
    try {
      if (captchaPort != null) {
        captchaPort.verifyOrThrow(request.captchaToken());
      }
      AuthService.LoginResult result = authService.login(request.account(), request.password(), request.tenantCode());
      return withSessionCookies(ResponseEntity.ok(), result).body(envelope("0", "success", tid, result));
    } catch (BusinessException ex) {
      return mapBusinessException(ex, tid);
    } catch (SQLException | RuntimeException ex) {
      log.warn("IAM login failed traceId={} errorType={}: {}", tid, ex.getClass().getSimpleName(), ex.getMessage());
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "IAM dependency unavailable", tid);
    }
  }

  @PostMapping("/refresh")
  public ResponseEntity<Map<String, Object>> refresh(
      @RequestBody(required = false) RefreshRequest request,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    if (request == null || request.refreshToken() == null || request.refreshToken().isBlank()
        || request.refreshToken().length() > 256) {
      return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "refreshToken is required", tid);
    }
    try {
      AuthService.LoginResult result = authService.refresh(request.refreshToken());
      return withSessionCookies(ResponseEntity.ok(), result).body(envelope("0", "success", tid, result));
    } catch (BusinessException ex) {
      return mapBusinessException(ex, tid);
    } catch (SQLException | RuntimeException ex) {
      log.warn("IAM login failed traceId={} errorType={}: {}", tid, ex.getClass().getSimpleName(), ex.getMessage());
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "IAM dependency unavailable", tid);
    }
  }

  @PostMapping("/password/change")
  public ResponseEntity<Map<String, Object>> changePassword(
      @RequestBody(required = false) ChangePasswordRequest request,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    if (credentialService == null) {
      return error(HttpStatus.NOT_IMPLEMENTED, "PASSWORD_CHANGE_NOT_CONFIGURED",
          "Password change service is not configured", tid);
    }
    if (request == null
        || request.account() == null || request.account().isBlank() || request.account().length() > 128
        || request.currentPassword() == null || request.currentPassword().isEmpty()
        || request.currentPassword().length() > 256
        || request.newPassword() == null || request.newPassword().isEmpty()
        || request.newPassword().length() > 256) {
      return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST",
          "account, currentPassword, and newPassword are required", tid);
    }
    try {
      credentialService.changePassword(request.account(), request.currentPassword(), request.newPassword());
      return withClearedCookies(ResponseEntity.ok()).body(envelope("0", "success", tid, null));
    } catch (BusinessException ex) {
      return mapBusinessException(ex, tid);
    } catch (SQLException | RuntimeException ex) {
      log.warn("IAM login failed traceId={} errorType={}: {}", tid, ex.getClass().getSimpleName(), ex.getMessage());
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "IAM dependency unavailable", tid);
    }
  }

  @PostMapping("/logout")
  public ResponseEntity<Map<String, Object>> logout(
      @RequestHeader HttpHeaders headers,
      @RequestBody(required = false) LogoutRequest request,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    String token = extractSingleAuthToken(headers);
    if (token == null) {
      return error(HttpStatus.UNAUTHORIZED, CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid);
    }
    try {
      authService.logout(token, request == null ? null : request.refreshToken());
      return withClearedCookies(ResponseEntity.ok()).body(envelope("0", "success", tid, null));
    } catch (BusinessException ex) {
      return mapBusinessException(ex, tid);
    } catch (RuntimeException ex) {
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "IAM dependency unavailable", tid);
    }
  }

  @PostMapping("/switch-tenant")
  public ResponseEntity<Map<String, Object>> switchTenant(
      @RequestHeader HttpHeaders headers,
      @RequestBody(required = false) SwitchTenantRequest request,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    String token = extractSingleAuthToken(headers);
    if (token == null) {
      return error(HttpStatus.UNAUTHORIZED, CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid);
    }
    if (request == null || request.tenantId() <= 0) {
      return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "tenantId must be positive", tid);
    }
    try {
      AuthService.LoginResult result = authService.switchTenant(token, request.tenantId());
      return withSessionCookies(ResponseEntity.ok(), result).body(envelope("0", "success", tid, result));
    } catch (BusinessException ex) {
      return mapBusinessException(ex, tid);
    } catch (SQLException | RuntimeException ex) {
      log.warn("IAM login failed traceId={} errorType={}: {}", tid, ex.getClass().getSimpleName(), ex.getMessage());
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "IAM dependency unavailable", tid);
    }
  }

  @GetMapping("/me")
  public ResponseEntity<Map<String, Object>> me(
      @RequestHeader HttpHeaders headers,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    String token = extractSingleAuthToken(headers);
    if (token == null) {
      return error(HttpStatus.UNAUTHORIZED, CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid);
    }
    try {
      AuthService.CurrentUserResult result = authService.currentUser(token);
      return ResponseEntity.ok(envelope("0", "success", tid, result));
    } catch (BusinessException ex) {
      return mapBusinessException(ex, tid);
    } catch (SQLException | RuntimeException ex) {
      log.warn("IAM login failed traceId={} errorType={}: {}", tid, ex.getClass().getSimpleName(), ex.getMessage());
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "IAM dependency unavailable", tid);
    }
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<Map<String, Object>> handleUnreadable() {
    return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Malformed JSON request", UUID.randomUUID().toString());
  }

  private static ResponseEntity<Map<String, Object>> mapBusinessException(BusinessException ex, String traceId) {
    int status = ex.error().httpStatus();
    return error(HttpStatus.valueOf(status), ex.error().code(), ex.getMessage(), traceId);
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

  private ResponseEntity.BodyBuilder withSessionCookies(
      ResponseEntity.BodyBuilder builder, AuthService.LoginResult result) {
    if (!cookieEnabled || result == null || result.token() == null || result.token().isBlank()) {
      return builder;
    }
    long maxAge = Math.max(60L, result.expiresIn());
    ResponseCookie session = ResponseCookie.from(SESSION_COOKIE, result.token())
        .httpOnly(true).secure(cookieSecure).sameSite("Strict").path("/").maxAge(maxAge).build();
    byte[] csrfBytes = new byte[24];
    SECURE_RANDOM.nextBytes(csrfBytes);
    String csrfValue = Base64.getUrlEncoder().withoutPadding().encodeToString(csrfBytes);
    ResponseCookie csrf = ResponseCookie.from(CSRF_COOKIE, csrfValue)
        .httpOnly(false).secure(cookieSecure).sameSite("Strict").path("/").maxAge(maxAge).build();
    return builder
        .header(HttpHeaders.SET_COOKIE, session.toString())
        .header(HttpHeaders.SET_COOKIE, csrf.toString());
  }

  private ResponseEntity.BodyBuilder withClearedCookies(ResponseEntity.BodyBuilder builder) {
    if (!cookieEnabled) {
      return builder;
    }
    ResponseCookie session = ResponseCookie.from(SESSION_COOKIE, "")
        .httpOnly(true).secure(cookieSecure).sameSite("Strict").path("/").maxAge(0).build();
    ResponseCookie csrf = ResponseCookie.from(CSRF_COOKIE, "")
        .httpOnly(false).secure(cookieSecure).sameSite("Strict").path("/").maxAge(0).build();
    return builder
        .header(HttpHeaders.SET_COOKIE, session.toString())
        .header(HttpHeaders.SET_COOKIE, csrf.toString());
  }

  private String extractSingleAuthToken(HttpHeaders headers) {
    String bearer = extractSingleBearerToken(headers);
    if (bearer != null || !cookieEnabled || headers == null) {
      return bearer;
    }
    List<String> cookieHeaders = headers.get(HttpHeaders.COOKIE);
    if (cookieHeaders == null || cookieHeaders.isEmpty()) {
      return null;
    }
    String found = null;
    for (String header : cookieHeaders) {
      if (header == null) continue;
      for (String part : header.split(";")) {
        String trimmed = part.trim();
        if (trimmed.startsWith(SESSION_COOKIE + "=")) {
          String val = trimmed.substring((SESSION_COOKIE + "=").length()).trim();
          if (val.isEmpty() || found != null) {
            return null;
          }
          found = val;
        }
      }
    }
    return found;
  }

  private static String extractSingleBearerToken(HttpHeaders headers) {
    List<String> values = headers == null ? null : headers.get(HttpHeaders.AUTHORIZATION);
    if (values == null || values.size() != 1) {
      return null;
    }
    String raw = values.get(0);
    if (raw == null || !raw.startsWith("Bearer ")) {
      return null;
    }
    String token = raw.substring("Bearer ".length()).trim();
    return token.isEmpty() ? null : token;
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
