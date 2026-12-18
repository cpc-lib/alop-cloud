package com.company.alop.agreement.interfaces.rest;

import com.company.alop.agreement.application.service.AgreementLifecycleService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "AGREEMENT")
@RequestMapping("/api/admin/v1/agreements")
public class AgreementV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final AgreementLifecycleService service;

  public AgreementV1Controller(AgreementLifecycleService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateAgreementReq(
      String agreementNo, String agreementType, long customerId, long quotationVersionId,
      long reservationId, Instant startTime, Instant endTime, String currency,
      BigDecimal totalAmount, BigDecimal depositAmount) {}
  public record SignAgreementReq(int version, String requestId) {}

  @RequirePermission("agreement:create")
  @PostMapping
  public ResponseEntity<Map<String, Object>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateAgreementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDraft(
        actor.tenantId(), req.agreementNo(), req.agreementType(), req.customerId(),
        req.quotationVersionId(), req.reservationId(), req.startTime(), req.endTime(),
        req.currency(), req.totalAmount(), req.depositAmount()));
  }

  @RequirePermission("agreement:approve")
  @PostMapping("/{agreementId}/submit")
  public ResponseEntity<Map<String, Object>> submit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.submit(actor.tenantId(), agreementId, version);
      return Map.of("agreementId", agreementId, "status", "SUBMITTED");
    });
  }

  @RequirePermission("agreement:sign")
  @PostMapping("/{agreementId}/sign")
  public ResponseEntity<Map<String, Object>> sign(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody SignAgreementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.sign(actor.tenantId(), agreementId, req.version(),
          req.requestId() != null ? req.requestId() : UUID.randomUUID().toString());
      return Map.of("agreementId", agreementId, "status", "SIGNED");
    });
  }

  @RequirePermission("agreement:terminate")
  @PostMapping("/{agreementId}/terminate")
  public ResponseEntity<Map<String, Object>> terminate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.requestTermination(actor.tenantId(), agreementId, version);
      return Map.of("agreementId", agreementId, "status", "TERMINATING");
    });
  }

  @RequirePermission("agreement:terminate")
  @PostMapping("/{agreementId}/close")
  public ResponseEntity<Map<String, Object>> close(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.close(actor.tenantId(), agreementId, version);
      return Map.of("agreementId", agreementId, "status", "CLOSED");
    });
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      if (data != null) body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "AGREEMENT_UNAVAILABLE", "message", "Agreement dependency unavailable", "traceId", tid));
    }
  }
}
