package com.company.alop.tenant.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.tenant.application.error.TenantCreateErrors;
import com.company.alop.tenant.application.error.TenantLifecycleErrors;
import com.company.alop.tenant.application.security.PlatformActor;
import com.company.alop.tenant.application.security.PlatformAuthorizationPort;
import com.company.alop.tenant.application.service.TenantLifecycleResult;
import com.company.alop.tenant.application.service.TenantLifecycleService;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Frozen V1 REST controller for platform Tenant lifecycle operations
 * (/api/platform/v1/tenants/{tenantId}/{suspend,resume,terminate}).
 */
@RestController
public final class TenantLifecycleV1Controller {
    public static final String LIFECYCLE_PERMISSION = "platform:tenant:suspend";

    private final PlatformAuthorizationPort authorizationPort;
    private final TenantLifecycleService lifecycleService;

    public TenantLifecycleV1Controller(PlatformAuthorizationPort authorizationPort,
            TenantLifecycleService lifecycleService) {
        this.authorizationPort = Objects.requireNonNull(authorizationPort, "authorizationPort");
        this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService");
    }

    @PostMapping(value = "/api/platform/v1/tenants/{tenantId}/suspend", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TenantLifecycleApiResponse> suspend(
            @PathVariable("tenantId") long tenantId,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody(required = false) ReasonRequest request) {
        return execute(tenantId, authorization, request, lifecycleService::suspend);
    }

    @PostMapping(value = "/api/platform/v1/tenants/{tenantId}/resume", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TenantLifecycleApiResponse> resume(
            @PathVariable("tenantId") long tenantId,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody(required = false) ReasonRequest request) {
        return execute(tenantId, authorization, request, lifecycleService::resume);
    }

    @PostMapping(value = "/api/platform/v1/tenants/{tenantId}/terminate", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TenantLifecycleApiResponse> terminate(
            @PathVariable("tenantId") long tenantId,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody(required = false) ReasonRequest request) {
        return execute(tenantId, authorization, request, lifecycleService::requestTermination);
    }

    @PostMapping(value = "/api/platform/v1/tenants/{tenantId}/finalize-termination", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TenantLifecycleApiResponse> finalizeTermination(
            @PathVariable("tenantId") long tenantId,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody(required = false) ReasonRequest request) {
        return execute(tenantId, authorization, request, lifecycleService::finalizeTermination);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<TenantLifecycleApiResponse> handleUnreadableInput() {
        return errorResponse(UUID.randomUUID().toString(), TenantCreateErrors.TENANT_INVALID_REQUEST);
    }

    private ResponseEntity<TenantLifecycleApiResponse> execute(long tenantId, String authorization,
            ReasonRequest request, LifecycleCommand command) {
        String traceId = UUID.randomUUID().toString();
        String validatedReason;
        try {
            if (tenantId <= 0 || request == null) {
                return errorResponse(traceId, TenantCreateErrors.TENANT_INVALID_REQUEST);
            }
            validatedReason = TenantLifecycleService.validateReason(request.reason());
        } catch (BusinessException invalid) {
            return errorResponse(traceId, invalid.error());
        }

        try {
            PlatformActor actor = authorizationPort.authorize(authorization, LIFECYCLE_PERMISSION);
            if (actor == null || actor.userId() <= 0) {
                return errorResponse(traceId, CommonErrors.TENANT_ACCESS_DENIED);
            }
            TenantLifecycleResult result = command.execute(tenantId, actor.userId(), validatedReason, traceId);
            return ResponseEntity.ok(TenantLifecycleApiResponse.ok(traceId, result));
        } catch (BusinessException failure) {
            ErrorDefinition error = failure.error();
            if (TenantCreateErrors.TENANT_CREATE_NOT_READY.code().equals(error.code())) {
                return errorResponse(traceId, TenantLifecycleErrors.TENANT_UNAVAILABLE);
            }
            return errorResponse(traceId, error);
        } catch (SQLException | RuntimeException failure) {
            return errorResponse(traceId, TenantLifecycleErrors.TENANT_UNAVAILABLE);
        }
    }

    private static ResponseEntity<TenantLifecycleApiResponse> errorResponse(String traceId, ErrorDefinition error) {
        return ResponseEntity.status(error.httpStatus()).body(TenantLifecycleApiResponse.error(traceId, error));
    }

    @FunctionalInterface
    private interface LifecycleCommand {
        TenantLifecycleResult execute(long tenantId, long actorUserId, String reason, String traceId)
                throws SQLException;
    }
}
