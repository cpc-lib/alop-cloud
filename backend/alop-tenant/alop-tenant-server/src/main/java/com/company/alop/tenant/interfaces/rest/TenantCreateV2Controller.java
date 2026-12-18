package com.company.alop.tenant.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.tenant.application.command.CreateTenantCommand;
import com.company.alop.tenant.application.error.TenantCreateErrors;
import com.company.alop.tenant.application.security.PlatformActor;
import com.company.alop.tenant.application.security.PlatformAuthorizationPort;
import com.company.alop.tenant.application.service.CreateTenantResult;
import com.company.alop.tenant.application.service.CreateTenantService;
import java.sql.SQLException;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tenant v2 create boundary: validates request fields before authorization, verifies
 * platform:tenant:create through IAM, dispatches the local transactional create/outbox
 * command, and returns 202 Accepted with CREATING status.
 */
@RestController
public final class TenantCreateV2Controller {
    public static final String CREATE_PERMISSION = "platform:tenant:create";

    private final PlatformAuthorizationPort authorizationPort;
    private final CreateTenantService createTenantService;

    public TenantCreateV2Controller(PlatformAuthorizationPort authorizationPort,
            CreateTenantService createTenantService) {
        this.authorizationPort = Objects.requireNonNull(authorizationPort, "authorizationPort");
        this.createTenantService = Objects.requireNonNull(createTenantService, "createTenantService");
    }

    @PostMapping("/api/platform/v2/tenants")
    public ResponseEntity<?> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody(required = false) CreateTenantRequestV2 request) {
        CreateTenantCommand command;
        try {
            command = toCommand(idempotencyKey, request);
        } catch (IllegalArgumentException invalid) {
            return errorResponse(TenantCreateErrors.TENANT_INVALID_REQUEST);
        }

        try {
            PlatformActor actor = authorizationPort.authorize(authorization, CREATE_PERMISSION);
            if (actor == null || actor.userId() <= 0) {
                return errorResponse(CommonErrors.TENANT_ACCESS_DENIED);
            }
            CreateTenantResult result = createTenantService.create(command);
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .body(CreateTenantAcceptedResponse.from(result));
        } catch (BusinessException failure) {
            return errorResponse(failure.error());
        } catch (SQLException | RuntimeException failure) {
            return errorResponse(TenantCreateErrors.TENANT_CREATE_NOT_READY);
        }
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<TenantCreateError> handleUnreadableBody() {
        return errorResponse(TenantCreateErrors.TENANT_INVALID_REQUEST);
    }

    private static CreateTenantCommand toCommand(String idempotencyKey, CreateTenantRequestV2 request) {
        if (request == null || request.adminUserId() == null) {
            throw new IllegalArgumentException("Tenant create request body and adminUserId are required");
        }
        return new CreateTenantCommand(
                idempotencyKey,
                request.tenantCreateRequestId(),
                request.tenantCode(),
                request.tenantName(),
                request.tenantType(),
                request.packageCode(),
                request.adminUserId(),
                request.timezone(),
                request.currency());
    }

    private static ResponseEntity<TenantCreateError> errorResponse(ErrorDefinition error) {
        return ResponseEntity.status(error.httpStatus()).body(TenantCreateError.from(error));
    }
}
