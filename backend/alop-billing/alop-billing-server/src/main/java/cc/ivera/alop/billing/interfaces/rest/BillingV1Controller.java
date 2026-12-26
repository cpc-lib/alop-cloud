package cc.ivera.alop.billing.interfaces.rest;

import cc.ivera.alop.billing.application.service.BillingService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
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
@DataScope(resourceType = "BILL")
@RequestMapping("/api/admin/v1")
public class BillingV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final BillingService service;

  public BillingV1Controller(BillingService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateBillReq(
      String billNo, long agreementId, long customerId,
      Instant periodStart, Instant periodEnd, LocalDate dueDate,
      List<BillingService.BillItemCmd> items) {}

  public record UtilityPreviewReq(long usagePeriodId) {}

  public record PropertyFeePreviewReq(long agreementId, long ruleId, LocalDate periodStart, LocalDate periodEnd) {}

  public record CreateUtilityTariffReq(
      String tariffPlanCode, String chargeType, String tariffMode, String currency,
      BigDecimal flatUnitPrice, List<BillingService.TariffTierCmd> tiers,
      List<BillingService.TouRateCmd> timeOfUseRates, Instant effectiveFrom, Instant effectiveTo) {}

  public record IssueBillResponse(long billId, String status) {}

  @RequirePermission("billing:property-fee:manage")
  @PostMapping("/bills")
  public ResponseEntity<ApiEnvelope<BillingService.BillRecord>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateBillReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDraftBill(
        actor.tenantId(), req.billNo(), req.agreementId(), req.customerId(),
        req.periodStart(), req.periodEnd(), req.dueDate(), req.items()));
  }

  @RequirePermission("finance:receivable:view")
  @GetMapping("/bills/{billId}")
  public ResponseEntity<ApiEnvelope<BillingService.BillRecord>> getBill(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("billId") long billId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.findBill(actor.tenantId(), billId)
        .orElseThrow(() -> new BusinessException(BillingService.BILLING_NOT_FOUND)));
  }

  @RequirePermission("billing:property-fee:manage")
  @PostMapping("/bills/{billId}/issue")
  public ResponseEntity<ApiEnvelope<IssueBillResponse>> issue(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("billId") long billId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.issueBill(actor.tenantId(), billId, version);
      return new IssueBillResponse(billId, "ISSUED");
    });
  }

  @RequirePermission("billing:utility-tariff:manage")
  @PostMapping("/billing/utility/preview")
  public ResponseEntity<ApiEnvelope<BillingService.UtilityPreviewResult>> previewUtility(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody UtilityPreviewReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.previewUtilityCharge(actor.tenantId(), req.usagePeriodId()));
  }

  @RequirePermission("billing:property-fee:manage")
  @PostMapping("/billing/property-management-fee/preview")
  public ResponseEntity<ApiEnvelope<BillingService.PropertyFeePreviewResult>> previewPropertyFee(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody PropertyFeePreviewReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.previewPropertyManagementFee(
        actor.tenantId(), req.agreementId(), req.ruleId(), req.periodStart(), req.periodEnd()));
  }

  @RequirePermission("billing:utility-tariff:manage")
  @PostMapping("/utility-tariffs")
  public ResponseEntity<ApiEnvelope<BillingService.UtilityTariffPlanView>> createUtilityTariff(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateUtilityTariffReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createUtilityTariffPlan(
        actor.tenantId(), req.tariffPlanCode(), req.chargeType(), req.tariffMode(),
        req.currency(), req.flatUnitPrice(), req.tiers(), req.timeOfUseRates(),
        req.effectiveFrom(), req.effectiveTo()));
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, SqlAction<T> action) {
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
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("BILLING_UNAVAILABLE", "Billing dependency unavailable", tid));
    }
  }
}
