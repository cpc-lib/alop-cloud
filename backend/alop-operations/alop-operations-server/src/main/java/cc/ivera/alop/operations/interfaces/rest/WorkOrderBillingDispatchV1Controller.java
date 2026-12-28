package cc.ivera.alop.operations.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.operations.application.service.WorkOrderBillingDispatchService;
import cc.ivera.alop.operations.domain.dispatch.NearbyTechnicianRecommender;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "WORK_ORDER")
@RequestMapping("/api/admin/v1/work-orders")
public class WorkOrderBillingDispatchV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private static final Logger log = LoggerFactory.getLogger(WorkOrderBillingDispatchV1Controller.class);

  private final WorkOrderBillingDispatchService service;

  public WorkOrderBillingDispatchV1Controller(WorkOrderBillingDispatchService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record UpsertChargeReq(
      Integer version,
      String chargeMode,
      String payerType,
      String responsibilityReason,
      BigDecimal materialFee,
      BigDecimal laborFee,
      BigDecimal vendorSettleAmount,
      String currency) {}

  public record ConfirmQuoteReq(int version) {}

  public record CreateDispatchReq(
      String dispatchMode,
      String assigneeType,
      Long assigneeId,
      Long supplierId,
      LocalDateTime respondDeadlineAt,
      Integer warrantyDays) {}

  public record ClaimPoolReq(
      int version,
      String assigneeType,
      long assigneeId,
      Long supplierId) {}

  public record CheckinReq(
      int version,
      BigDecimal checkinLat,
      BigDecimal checkinLng,
      String beforeFileIds) {}

  public record CompleteDispatchReq(
      int version,
      String afterFileIds) {}

  public record DispatchItemsResponse<T>(List<T> items) {}

  public record RecommendDispatchReq(
      double orderLat,
      double orderLng,
      Integer maxDistanceMeters,
      Integer limit,
      List<NearbyTechnicianRecommender.TechnicianLocation> candidates) {}

  @RequirePermission("asset:edit")
  @PostMapping("/dispatch/recommend")
  public ResponseEntity<ApiEnvelope<DispatchItemsResponse<NearbyTechnicianRecommender.TechnicianRecommendation>>>
      recommendTechnicians(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @RequestBody RecommendDispatchReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    int safeLimit = req.limit() == null ? 5 : req.limit();
    List<NearbyTechnicianRecommender.TechnicianRecommendation> ranked = NearbyTechnicianRecommender.recommend(
        req.orderLat(), req.orderLng(), req.candidates(), req.maxDistanceMeters(), safeLimit);
    return execute(traceId, () -> new DispatchItemsResponse<>(ranked));
  }

  @RequirePermission("asset:edit")
  @GetMapping("/{workOrderId}/charge")
  public ResponseEntity<ApiEnvelope<WorkOrderBillingDispatchService.ChargeView>> getCharge(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.getCharge(actor.tenantId(), workOrderId));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{workOrderId}/charge")
  public ResponseEntity<ApiEnvelope<WorkOrderBillingDispatchService.ChargeView>> upsertCharge(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestBody UpsertChargeReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.upsertCharge(
        actor.tenantId(),
        workOrderId,
        req.version(),
        req.chargeMode(),
        req.payerType(),
        req.responsibilityReason(),
        req.materialFee(),
        req.laborFee(),
        req.vendorSettleAmount(),
        req.currency()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{workOrderId}/charge/confirm-quote")
  public ResponseEntity<ApiEnvelope<WorkOrderBillingDispatchService.ChargeView>> confirmQuote(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestBody ConfirmQuoteReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.confirmQuote(actor.tenantId(), workOrderId, req.version()));
  }

  @RequirePermission("asset:edit")
  @GetMapping("/{workOrderId}/dispatches")
  public ResponseEntity<ApiEnvelope<DispatchItemsResponse<WorkOrderBillingDispatchService.DispatchView>>> listDispatches(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new DispatchItemsResponse<>(service.listDispatchesByWorkOrder(actor.tenantId(), workOrderId)));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{workOrderId}/dispatches")
  public ResponseEntity<ApiEnvelope<WorkOrderBillingDispatchService.DispatchView>> createDispatch(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestBody CreateDispatchReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDispatch(
        actor.tenantId(),
        workOrderId,
        req.dispatchMode(),
        req.assigneeType(),
        req.assigneeId(),
        req.supplierId(),
        req.respondDeadlineAt(),
        req.warrantyDays()));
  }

  @RequirePermission("asset:edit")
  @GetMapping("/dispatch-pool")
  public ResponseEntity<ApiEnvelope<DispatchItemsResponse<WorkOrderBillingDispatchService.PoolSummaryView>>> listPool(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "limit", defaultValue = "30") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new DispatchItemsResponse<>(service.listOpenPoolSummaries(actor.tenantId(), limit)));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/dispatches/{dispatchId}/claim")
  public ResponseEntity<ApiEnvelope<WorkOrderBillingDispatchService.DispatchView>> claimPool(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dispatchId") long dispatchId,
      @RequestBody ClaimPoolReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.claimPoolDispatch(
        actor.tenantId(), dispatchId, req.version(), req.assigneeType(), req.assigneeId(), req.supplierId()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/dispatches/{dispatchId}/checkin")
  public ResponseEntity<ApiEnvelope<WorkOrderBillingDispatchService.DispatchView>> checkin(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dispatchId") long dispatchId,
      @RequestBody CheckinReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.checkinDispatch(
        actor.tenantId(), dispatchId, req.version(), req.checkinLat(), req.checkinLng(), req.beforeFileIds()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/dispatches/{dispatchId}/complete")
  public ResponseEntity<ApiEnvelope<WorkOrderBillingDispatchService.CompleteDispatchResult>> complete(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dispatchId") long dispatchId,
      @RequestBody CompleteDispatchReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.completeDispatch(
        actor.tenantId(), dispatchId, req.version(), req.afterFileIds()));
  }

  @FunctionalInterface
  private interface Action<T> { T run(); }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, Action<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (RuntimeException ex) {
      log.warn("Operations billing/dispatch request failed (traceId={}): {}", tid, ex.getMessage(), ex);
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("OPERATIONS_UNAVAILABLE", "Operations service unavailable", tid));
    }
  }
}
