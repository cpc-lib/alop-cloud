package cc.ivera.alop.iam.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.iam.application.service.AuthService;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcMembershipProfileRepository;
import java.sql.SQLException;
import java.util.List;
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

  public record UpdateProfileResponse(long userId, long tenantId, String displayName, String email, String phone) {}

  @PutMapping("/me/profile")
  public ResponseEntity<ApiEnvelope<UpdateProfileResponse>> updateMyProfile(
      @RequestHeader HttpHeaders headers,
      @RequestBody(required = false) UpdateProfileReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    String token = extractSingleBearerToken(headers);
    if (token == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(ApiEnvelope.error(CommonErrors.TENANT_CONTEXT_REQUIRED.code(), "Unauthorized", tid));
    }
    AuthService authService = authServiceProvider.getIfAvailable();
    DataSource dataSource = dataSourceProvider.getIfAvailable();
    if (authService == null || dataSource == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("IAM_UNAVAILABLE", "IAM dependency unavailable", tid));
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
      new JdbcMembershipProfileRepository(dataSource)
          .updateDisplayName(activeTenantId, current.userId(), nextDisplayName);
      return ResponseEntity.ok(ApiEnvelope.ok(new UpdateProfileResponse(
          current.userId(),
          activeTenantId,
          nextDisplayName,
          req != null && req.email() != null ? req.email() : "",
          req != null && req.phone() != null ? req.phone() : ""), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("IAM_UNAVAILABLE", "IAM dependency unavailable", tid));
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
