package com.company.alop.tenant.interfaces.internal;

import com.company.alop.tenant.api.dto.TenantAdmissionError;
import com.company.alop.tenant.api.dto.TenantAdmissionResponse;
import com.company.alop.tenant.application.port.TenantAdmissionRepository;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal mTLS endpoint for Gateway live Tenant ACTIVE admission checks.
 * Accepts only a single positive X-Selected-Tenant-Id header; never reads a body or JWT.
 */
@RestController
@RequestMapping("/internal/tenant/v1/admission")
public final class TenantAdmissionController {
    public static final String SELECTED_TENANT_HEADER = "X-Selected-Tenant-Id";

    private final TenantAdmissionRepository admissionRepository;

    public TenantAdmissionController(TenantAdmissionRepository admissionRepository) {
        this.admissionRepository = Objects.requireNonNull(admissionRepository, "admissionRepository");
    }

    @PostMapping(value = "/verify", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> verify(@RequestHeader HttpHeaders headers) {
        long tenantId = parseSinglePositiveTenantId(headers);
        if (tenantId <= 0) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new TenantAdmissionError("TENANT_INVALID_REQUEST"));
        }
        try {
            Optional<TenantStatus> statusOpt = admissionRepository.findStatusById(tenantId);
            if (statusOpt.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(new TenantAdmissionError("TENANT_NOT_FOUND"));
            }
            TenantStatus status = statusOpt.get();
            if (status != TenantStatus.ACTIVE) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(new TenantAdmissionError("TENANT_DISABLED"));
            }
            return ResponseEntity.ok(new TenantAdmissionResponse(tenantId, status.name(), true));
        } catch (SQLException | RuntimeException failure) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new TenantAdmissionError("TENANT_UNAVAILABLE"));
        }
    }

    private static long parseSinglePositiveTenantId(HttpHeaders headers) {
        if (headers == null) {
            return -1L;
        }
        List<String> values = headers.get(SELECTED_TENANT_HEADER);
        if (values == null || values.size() != 1) {
            return -1L;
        }
        String raw = values.get(0);
        if (raw == null || !raw.matches("[1-9][0-9]*")) {
            return -1L;
        }
        try {
            long value = Long.parseLong(raw);
            return value > 0 ? value : -1L;
        } catch (NumberFormatException overflow) {
            return -1L;
        }
    }
}
