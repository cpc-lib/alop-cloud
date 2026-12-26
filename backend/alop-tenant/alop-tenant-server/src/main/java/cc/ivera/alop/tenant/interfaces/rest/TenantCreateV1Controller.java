package cc.ivera.alop.tenant.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.tenant.application.command.CreateTenantCommand;
import cc.ivera.alop.tenant.application.error.TenantCreateErrors;
import cc.ivera.alop.tenant.application.security.PlatformActor;
import cc.ivera.alop.tenant.application.security.PlatformAuthorizationPort;
import cc.ivera.alop.tenant.application.service.CreateTenantResult;
import cc.ivera.alop.tenant.application.service.CreateTenantService;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Frozen V1 tenant creation endpoint (POST /api/platform/v1/tenants) aligned with
 * spec/alop-v7.0/04-openapi/tenant.yaml, backed by the hardened transactional provisioning service.
 */
@RestController
public final class TenantCreateV1Controller {

  private final PlatformAuthorizationPort authorizationPort;
  private final CreateTenantService createTenantService;

  public TenantCreateV1Controller(
      PlatformAuthorizationPort authorizationPort, CreateTenantService createTenantService) {
    this.authorizationPort = Objects.requireNonNull(authorizationPort, "authorizationPort");
    this.createTenantService = Objects.requireNonNull(createTenantService, "createTenantService");
  }

  public record CreateTenantV1Req(
      String tenantCreateRequestId,
      String tenantCode,
      String tenantName,
      String tenantType,
      String packageCode,
      Long adminUserId,
      String timezone,
      String currency) {}

  @PostMapping("/api/platform/v1/tenants")
  public ResponseEntity<ApiEnvelope<CreateTenantAcceptedResponse>> create(
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
      @RequestHeader(value = "Authorization", required = false) String authorization,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId,
      @RequestBody(required = false) CreateTenantV1Req request) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    CreateTenantCommand command;
    try {
      if (request == null || request.adminUserId() == null || idempotencyKey == null || idempotencyKey.isBlank()) {
        throw new IllegalArgumentException("Missing required fields");
      }
      String reqId = (request.tenantCreateRequestId() != null && !request.tenantCreateRequestId().isBlank())
          ? request.tenantCreateRequestId().trim()
          : "v1-" + idempotencyKey.trim();
      command = new CreateTenantCommand(
          idempotencyKey,
          reqId,
          request.tenantCode(),
          request.tenantName(),
          request.tenantType(),
          request.packageCode(),
          request.adminUserId(),
          request.timezone(),
          request.currency());
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error(TenantCreateErrors.TENANT_INVALID_REQUEST.code(), ex.getMessage(), tid));
    }

    try {
      PlatformActor actor = authorizationPort.authorize(authorization, TenantCreateV2Controller.CREATE_PERMISSION);
      if (actor == null || actor.userId() <= 0) {
        return ResponseEntity.status(CommonErrors.TENANT_ACCESS_DENIED.httpStatus())
            .body(ApiEnvelope.error(CommonErrors.TENANT_ACCESS_DENIED.code(), "Access denied", tid));
      }
      CreateTenantResult result = createTenantService.create(command);
      return ResponseEntity.ok(ApiEnvelope.ok(CreateTenantAcceptedResponse.from(result), tid));
    } catch (BusinessException failure) {
      return ResponseEntity.status(failure.error().httpStatus())
          .body(ApiEnvelope.error(failure.error().code(), failure.getMessage(), tid));
    } catch (SQLException | RuntimeException failure) {
      return ResponseEntity.status(TenantCreateErrors.TENANT_CREATE_NOT_READY.httpStatus())
          .body(ApiEnvelope.error(TenantCreateErrors.TENANT_CREATE_NOT_READY.code(), "Tenant create unavailable", tid));
    }
  }
}
