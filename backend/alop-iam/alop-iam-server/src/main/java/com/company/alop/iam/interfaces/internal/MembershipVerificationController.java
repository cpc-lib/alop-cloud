package com.company.alop.iam.interfaces.internal;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.iam.api.dto.MembershipVerificationError;
import com.company.alop.iam.api.dto.MembershipVerificationResponse;
import com.company.alop.iam.application.service.MembershipVerificationPort;
import java.sql.SQLException;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal mTLS endpoint for Gateway live membership verification.
 * Accepts only Authorization and X-Selected-Tenant-Id headers; never reads a JSON body
 * and never logs or echoes access tokens.
 */
@RestController
@RequestMapping("/internal/iam/v1/membership")
public final class MembershipVerificationController {
    private static final int MAX_BEARER_TOKEN_LENGTH = 8192;

    private final MembershipVerificationPort verificationService;

    public MembershipVerificationController(MembershipVerificationPort verificationService) {
        this.verificationService = Objects.requireNonNull(verificationService, "verificationService");
    }

    @PostMapping("/verify")
    public ResponseEntity<?> verify(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-Selected-Tenant-Id", required = false) String selectedTenantHeader) {
        String token = extractBearerToken(authorization);
        long selectedTenantId = parsePositiveTenantId(selectedTenantHeader);
        if (token == null || selectedTenantId <= 0) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new MembershipVerificationError("TENANT_CONTEXT_REQUIRED"));
        }
        try {
            TenantContext verified = verificationService.verify(token, selectedTenantId);
            return ResponseEntity.ok(new MembershipVerificationResponse(
                    verified.userId(), verified.tenantId(), verified.membershipId()));
        } catch (BusinessException failure) {
            return ResponseEntity.status(failure.error().httpStatus())
                    .body(new MembershipVerificationError(failure.error().code()));
        } catch (SQLException | RuntimeException failure) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new MembershipVerificationError("IAM_UNAVAILABLE"));
        }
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

    private static long parsePositiveTenantId(String header) {
        if (header == null || !header.matches("[1-9][0-9]*")) {
            return -1L;
        }
        try {
            long value = Long.parseLong(header);
            return value > 0 ? value : -1L;
        } catch (NumberFormatException overflow) {
            return -1L;
        }
    }
}
