package com.company.alop.iam.interfaces.internal;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.iam.api.dto.PlatformAuthorizationError;
import com.company.alop.iam.api.dto.PlatformAuthorizationRequest;
import com.company.alop.iam.api.dto.PlatformAuthorizationResponse;
import com.company.alop.iam.application.service.PlatformAuthorizationDecision;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import java.sql.SQLException;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal mTLS endpoint verifying a platform Bearer JWT and active platform RBAC chain.
 * Never logs bearer tokens and never discloses role/SQL internals on error.
 */
@RestController
@RequestMapping("/internal/iam/v1/platform")
public final class PlatformAuthorizationController {
    private static final int MAX_BEARER_TOKEN_LENGTH = 8192;
    private static final int MAX_PERMISSION_CODE_LENGTH = 128;

    private final PlatformAuthorizationService authorizationService;

    public PlatformAuthorizationController(PlatformAuthorizationService authorizationService) {
        this.authorizationService = Objects.requireNonNull(authorizationService, "authorizationService");
    }

    @PostMapping("/authorize")
    public ResponseEntity<?> authorize(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody(required = false) PlatformAuthorizationRequest request) {
        String token = extractBearerToken(authorization);
        if (token == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new PlatformAuthorizationError("TENANT_CONTEXT_REQUIRED"));
        }
        if (request == null || request.permissionCode() == null
                || request.permissionCode().isBlank()
                || request.permissionCode().length() > MAX_PERMISSION_CODE_LENGTH) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new PlatformAuthorizationError("TENANT_INVALID_REQUEST"));
        }
        try {
            PlatformAuthorizationDecision decision = authorizationService.authorize(
                    token, request.permissionCode());
            return ResponseEntity.ok(new PlatformAuthorizationResponse(
                    decision.userId(), decision.permissionCode()));
        } catch (BusinessException failure) {
            return ResponseEntity.status(failure.error().httpStatus())
                    .body(new PlatformAuthorizationError(failure.error().code()));
        } catch (SQLException | RuntimeException failure) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new PlatformAuthorizationError("IAM_UNAVAILABLE"));
        }
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<PlatformAuthorizationError> handleUnreadableBody() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new PlatformAuthorizationError("TENANT_INVALID_REQUEST"));
    }

    private static String extractBearerToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return null;
        }
        String token = authorization.substring("Bearer ".length());
        if (token.isEmpty() || token.length() > MAX_BEARER_TOKEN_LENGTH) {
            return null;
        }
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c < 0x21 || c > 0x7E) {
                return null;
            }
        }
        return token;
    }
}
