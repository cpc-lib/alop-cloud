package com.company.alop.iam.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.iam.application.service.AuthService;
import com.company.alop.iam.application.service.AuthSessionUnavailableException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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

  private final AuthService authService;

  public AuthV1Controller(AuthService authService) {
    this.authService = Objects.requireNonNull(authService, "authService must not be null");
  }

  public record LoginRequest(String account, String password, String captchaToken, String tenantCode) {
  }

  public record SwitchTenantRequest(long tenantId) {
  }

  public record RefreshRequest(String refreshToken) {
  }

  public record LogoutRequest(String refreshToken) {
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
      AuthService.LoginResult result = authService.login(request.account(), request.password(), request.tenantCode());
      return ResponseEntity.ok(envelope("0", "success", tid, result));
    } catch (BusinessException ex) {
      return mapBusinessException(ex, tid);
    } catch (SQLException | RuntimeException ex) {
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
      return ResponseEntity.ok(envelope("0", "success", tid, result));
    } catch (BusinessException ex) {
      return mapBusinessException(ex, tid);
    } catch (SQLException | RuntimeException ex) {
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "IAM dependency unavailable", tid);
    }
  }

  @PostMapping("/logout")
  public ResponseEntity<Map<String, Object>> logout(
      @RequestHeader HttpHeaders headers,
      @RequestBody(required = false) LogoutRequest request,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    String token = extractSingleBearerToken(headers);
    if (token == null) {
      return error(HttpStatus.UNAUTHORIZED, CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid);
    }
    try {
      authService.logout(token, request == null ? null : request.refreshToken());
      return ResponseEntity.ok(envelope("0", "success", tid, null));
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
    String token = extractSingleBearerToken(headers);
    if (token == null) {
      return error(HttpStatus.UNAUTHORIZED, CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid);
    }
    if (request == null || request.tenantId() <= 0) {
      return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "tenantId must be positive", tid);
    }
    try {
      AuthService.LoginResult result = authService.switchTenant(token, request.tenantId());
      return ResponseEntity.ok(envelope("0", "success", tid, result));
    } catch (BusinessException ex) {
      return mapBusinessException(ex, tid);
    } catch (SQLException | RuntimeException ex) {
      return error(HttpStatus.SERVICE_UNAVAILABLE, "IAM_UNAVAILABLE", "IAM dependency unavailable", tid);
    }
  }

  @GetMapping("/me")
  public ResponseEntity<Map<String, Object>> me(
      @RequestHeader HttpHeaders headers,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    String token = extractSingleBearerToken(headers);
    if (token == null) {
      return error(HttpStatus.UNAUTHORIZED, CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid);
    }
    try {
      AuthService.CurrentUserResult result = authService.currentUser(token);
      return ResponseEntity.ok(envelope("0", "success", tid, result));
    } catch (BusinessException ex) {
      return mapBusinessException(ex, tid);
    } catch (SQLException | RuntimeException ex) {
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
