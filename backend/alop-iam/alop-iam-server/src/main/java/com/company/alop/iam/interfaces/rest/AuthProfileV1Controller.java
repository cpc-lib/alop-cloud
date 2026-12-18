package com.company.alop.iam.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.iam.application.service.AuthService;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Profile update endpoint aligned with iam.yaml (PUT /api/admin/v1/auth/me/profile). */
@RestController
@RequestMapping("/api/admin/v1/auth")
public class AuthProfileV1Controller {

  private final ObjectProvider<AuthService> authServiceProvider;
  private final ObjectProvider<DataSource> dataSourceProvider;

  public AuthProfileV1Controller(
      ObjectProvider<AuthService> authServiceProvider,
      ObjectProvider<DataSource> dataSourceProvider) {
    this.authServiceProvider = authServiceProvider;
    this.dataSourceProvider = dataSourceProvider;
  }

  public record UpdateProfileReq(String displayName, String email, String phone, String avatarUrl) {}

  @PutMapping("/me/profile")
  public ResponseEntity<Map<String, Object>> updateMyProfile(
      @RequestHeader HttpHeaders headers,
      @RequestBody(required = false) UpdateProfileReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    String token = extractSingleBearerToken(headers);
    if (token == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(Map.of("code", CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "message", "Unauthorized", "traceId", tid));
    }
    AuthService authService = authServiceProvider.getIfAvailable();
    DataSource dataSource = dataSourceProvider.getIfAvailable();
    if (authService == null || dataSource == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "IAM_UNAVAILABLE", "message", "IAM dependency unavailable", "traceId", tid));
    }
    try {
      AuthService.CurrentUserResult current = authService.currentUser(token);
      long activeTenantId = current.memberships().stream()
          .filter(AuthService.MembershipView::isDefault)
          .map(AuthService.MembershipView::tenantId)
          .findFirst()
          .orElse(current.memberships().get(0).tenantId());
      String nextDisplayName = (req != null && req.displayName() != null && !req.displayName().isBlank())
          ? req.displayName().trim() : current.displayName();
      try (Connection conn = dataSource.getConnection();
           PreparedStatement ps = conn.prepareStatement(
               "UPDATE tenant_user_membership SET display_name = ?, version = version + 1 "
                   + "WHERE tenant_id = ? AND user_id = ? AND status = 'ACTIVE'")) {
        ps.setString(1, nextDisplayName);
        ps.setLong(2, activeTenantId);
        ps.setLong(3, current.userId());
        ps.executeUpdate();
      }
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      body.put("data", Map.of(
          "userId", current.userId(),
          "tenantId", activeTenantId,
          "displayName", nextDisplayName,
          "email", req != null && req.email() != null ? req.email() : "",
          "phone", req != null && req.phone() != null ? req.phone() : ""));
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "IAM_UNAVAILABLE", "message", "IAM dependency unavailable", "traceId", tid));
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
}
