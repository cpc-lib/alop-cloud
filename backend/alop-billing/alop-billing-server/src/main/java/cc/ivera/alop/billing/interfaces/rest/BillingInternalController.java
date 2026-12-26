package cc.ivera.alop.billing.interfaces.rest;

import cc.ivera.alop.billing.application.service.BillingService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.sql.SQLException;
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
  public ResponseEntity<ApiEnvelope<BillingService.MaterializePlanResult>> materialize(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("agreementId") long agreementId,
      @RequestBody MaterializeReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      boolean rebuild = Boolean.TRUE.equals(req.forceRebuild());
      BillingService.MaterializePlanResult res = service.materializeBillingRules(
          tenantId, agreementId, req.agreementSnapshotVersion(), rebuild);
      return ResponseEntity.ok(ApiEnvelope.ok(res, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("BILLING_UNAVAILABLE", "Billing dependency unavailable", tid));
    }
  }
}
