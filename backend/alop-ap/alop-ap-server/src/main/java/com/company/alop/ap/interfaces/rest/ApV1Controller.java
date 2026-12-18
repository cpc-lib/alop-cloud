package com.company.alop.ap.interfaces.rest;

import com.company.alop.ap.application.service.ApPayableService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "AP")
@RequestMapping("/api/admin/v1/ap/payables")
public class ApV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final ApPayableService service;

  public ApV1Controller(ApPayableService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record PayoutReq(int version, BigDecimal payoutAmount) {}

  @RequirePermission("ap:payout:execute")
  @PostMapping("/{payableId}/payout")
  public ResponseEntity<Map<String, Object>> payout(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("payableId") long payableId,
      @RequestBody PayoutReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      service.recordPayout(actor.tenantId(), payableId, req.version(), req.payoutAmount());
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
      body.put("data", Map.of("payableId", payableId));
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "AP_UNAVAILABLE", "message", "AP dependency unavailable", "traceId", tid));
    }
  }
}
