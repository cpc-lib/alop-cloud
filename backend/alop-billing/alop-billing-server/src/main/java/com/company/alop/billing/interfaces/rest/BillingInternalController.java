package com.company.alop.billing.interfaces.rest;

import com.company.alop.billing.application.service.BillingService;
import com.company.alop.framework.common.error.BusinessException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Internal billing rule materialization endpoint called by agreement lifecycle flows. */
@RestController
@RequestMapping("/internal/v1/agreements")
public class BillingInternalController {

  private final BillingService service;

  public BillingInternalController(BillingService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record MaterializeReq(int agreementSnapshotVersion, Boolean forceRebuild) {}

  @PostMapping("/{agreementId}/billing-rules/materialize")
  public ResponseEntity<Map<String, Object>> materialize(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("agreementId") long agreementId,
      @RequestBody MaterializeReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      boolean rebuild = Boolean.TRUE.equals(req.forceRebuild());
      BillingService.MaterializePlanResult res = service.materializeBillingRules(
          tenantId, agreementId, req.agreementSnapshotVersion(), rebuild);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      body.put("data", res);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "BILLING_UNAVAILABLE", "message", "Billing dependency unavailable", "traceId", tid));
    }
  }
}
