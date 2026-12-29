package cc.ivera.alop.agreement.interfaces.sale;

import cc.ivera.alop.agreement.application.sale.SalePresaleService;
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
import org.springframework.web.bind.annotation.RestController;

/** REST controller for Approach 1 presale lifecycle under {@code /api/admin/v1/sales/**}. */
@RestController
@DataScope(resourceType = "SALE")
@RequestMapping("/api/admin/v1/sales")
public class SalePresaleV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final SalePresaleService service;

  public SalePresaleV1Controller(SalePresaleService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record PermitReq(
      long assetId, String permitNo, String authority, BigDecimal approvedArea,
      int approvedUnits, Instant validFrom, Instant validTo) {}

  public record EscrowReq(
      long assetId, long permitId, String bankCode, String bankName,
      String accountCiphertext, String accountMasked, String accountType, BigDecimal capAmount) {}

  public record SubscriptionReq(
      long permitId, long assetId, long customerId, String deliveryMode,
      BigDecimal agreedTotalPrice, BigDecimal depositAmount, String depositRule,
      Instant expireAt, Long orgId, Long teamId, List<SalePresaleService.SubscriptionItemCmd> items) {}

  public record SignContractReq(
      long subscriptionId, long escrowAccountId, String paymentMethod,
      BigDecimal downPaymentRatio, BigDecimal landCostDeduction, LocalDate plannedDeliveryDate) {}

  public record FilingSubmitReq(String provider, boolean timeoutUnknown) {}

  public record FilingConfirmReq(int version, String status, String govFilingNo) {}

  public record AreaSettleReq(BigDecimal measuredArea, String rule, BigDecimal excessRefundMultiplier) {}

  public record TitleTransferReq(boolean deedTaxCleared, boolean maintenanceFundCleared, String certNo) {}

  public record CancelApplyReq(
      String sourceType, long sourceId, String reasonCode,
      BigDecimal refundableAmount, BigDecimal forfeitedDeposit, BigDecimal penaltyAmount) {}

  public record CancelApproveReq(int version) {}

  public record ConfirmDepositReq(BigDecimal paidAmount, int version) {}

  public record SettleMilestoneReq(BigDecimal paidAmount, int version) {}

  public record MortgageReq(
      String bankCode, String bankName, BigDecimal loanAmount,
      int termMonths, long escrowAccountId, String status) {}

  public record AccrueCommissionReq(
      String channelType, long supplierId, BigDecimal baseAmount,
      BigDecimal rate, String triggerStage, String initialStatus) {}

  public record CommissionEligibleReq(int version) {}

  public record MilestoneListResponse(List<SalePresaleService.MilestoneView> items) {}

  public record IdResponse(long id) {}
  public record IdStatusResponse(long id, String status) {}

  @RequirePermission("agreement:create")
  @PostMapping("/permits")
  public ResponseEntity<ApiEnvelope<IdResponse>> createPermit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody PermitReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new IdResponse(service.createPermit(
        actor.tenantId(), req.assetId(), req.permitNo(), req.authority(),
        req.approvedArea(), req.approvedUnits(), req.validFrom(), req.validTo())));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/escrow-accounts")
  public ResponseEntity<ApiEnvelope<IdResponse>> createEscrow(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody EscrowReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new IdResponse(service.createEscrowAccount(
        actor.tenantId(), req.assetId(), req.permitId(), req.bankCode(), req.bankName(),
        req.accountCiphertext(), req.accountMasked(), req.accountType(), req.capAmount(), actor.userId())));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/subscriptions")
  public ResponseEntity<ApiEnvelope<Object>> createSubscription(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody SubscriptionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createAndReserveSubscription(
        actor.tenantId(), req.permitId(), req.assetId(), req.customerId(), req.deliveryMode(),
        req.agreedTotalPrice(), req.depositAmount(), req.depositRule(), req.expireAt(),
        req.orgId(), req.teamId(), actor.userId(), req.items()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/subscriptions/{subscriptionId}/confirm-deposit")
  public ResponseEntity<ApiEnvelope<IdStatusResponse>> confirmSubscriptionDeposit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("subscriptionId") long subscriptionId,
      @RequestBody ConfirmDepositReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.confirmSubscriptionDepositPaid(actor.tenantId(), subscriptionId, req.paidAmount(), req.version());
      return new IdStatusResponse(subscriptionId, "ACTIVE");
    });
  }

  @RequirePermission("agreement:create")
  @GetMapping("/contracts/{contractId}/milestones")
  public ResponseEntity<ApiEnvelope<MilestoneListResponse>> listMilestones(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("contractId") long contractId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new MilestoneListResponse(service.listMilestones(actor.tenantId(), contractId)));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/milestones/{milestoneId}/settle")
  public ResponseEntity<ApiEnvelope<IdStatusResponse>> settleMilestone(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("milestoneId") long milestoneId,
      @RequestBody SettleMilestoneReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.markMilestoneSettled(actor.tenantId(), milestoneId, req.paidAmount(), req.version());
      return new IdStatusResponse(milestoneId, "SETTLED");
    });
  }

  @RequirePermission("agreement:create")
  @PostMapping("/contracts/{contractId}/mortgages")
  public ResponseEntity<ApiEnvelope<IdResponse>> recordMortgage(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("contractId") long contractId,
      @RequestBody MortgageReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new IdResponse(service.createAndUpdateMortgage(
        actor.tenantId(), contractId, req.bankCode(), req.bankName(), req.loanAmount(),
        req.termMonths(), req.escrowAccountId(), req.status())));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/contracts/{contractId}/commissions")
  public ResponseEntity<ApiEnvelope<SalePresaleService.CommissionView>> accrueCommission(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("contractId") long contractId,
      @RequestBody AccrueCommissionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.accrueCommission(
        actor.tenantId(), contractId, req.channelType(), req.supplierId(),
        req.baseAmount(), req.rate(), req.triggerStage(), req.initialStatus()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/commissions/{commissionId}/eligible")
  public ResponseEntity<ApiEnvelope<IdStatusResponse>> markCommissionEligible(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("commissionId") long commissionId,
      @RequestBody CommissionEligibleReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.markCommissionEligible(actor.tenantId(), commissionId, req.version(), actor.userId());
      return new IdStatusResponse(commissionId, "ELIGIBLE");
    });
  }

  @RequirePermission("agreement:create")
  @PostMapping("/contracts/sign")
  public ResponseEntity<ApiEnvelope<Object>> signContract(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody SignContractReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createAndSignContractFromSubscription(
        actor.tenantId(), req.subscriptionId(), req.escrowAccountId(), req.paymentMethod(),
        req.downPaymentRatio(), req.landCostDeduction(), req.plannedDeliveryDate(), actor.userId()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/contracts/{contractId}/filing")
  public ResponseEntity<ApiEnvelope<Object>> submitFiling(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("contractId") long contractId,
      @RequestBody FilingSubmitReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.submitFiling(
        actor.tenantId(), contractId, req.provider(), req.timeoutUnknown(), actor.userId()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/filings/{filingId}/confirm")
  public ResponseEntity<ApiEnvelope<Object>> confirmFiling(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("filingId") long filingId,
      @RequestBody FilingConfirmReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.confirmFilingResult(
        actor.tenantId(), filingId, req.version(), req.status(), req.govFilingNo(), actor.userId()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/contracts/{contractId}/area-settlements")
  public ResponseEntity<ApiEnvelope<Object>> settleArea(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("contractId") long contractId,
      @RequestBody AreaSettleReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.settleAreaDifference(
        actor.tenantId(), contractId, req.measuredArea(), req.rule(),
        req.excessRefundMultiplier(), actor.userId()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/contracts/{contractId}/title-transfer")
  public ResponseEntity<ApiEnvelope<IdResponse>> completeTitleTransfer(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("contractId") long contractId,
      @RequestBody TitleTransferReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new IdResponse(service.completeTitleTransfer(
        actor.tenantId(), contractId, req.deedTaxCleared(), req.maintenanceFundCleared(),
        req.certNo(), actor.userId())));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/cancellations")
  public ResponseEntity<ApiEnvelope<IdResponse>> applyCancellation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CancelApplyReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new IdResponse(service.applyCancellation(
        actor.tenantId(), req.sourceType(), req.sourceId(), req.reasonCode(),
        actor.userId(), req.refundableAmount(), req.forfeitedDeposit(), req.penaltyAmount())));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/cancellations/{cancelId}/approve")
  public ResponseEntity<ApiEnvelope<IdStatusResponse>> approveCancellation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("cancelId") long cancelId,
      @RequestBody CancelApproveReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.approveCancellation(actor.tenantId(), cancelId, req.version(), actor.userId());
      return new IdStatusResponse(cancelId, "APPROVED");
    });
  }

  @FunctionalInterface
  private interface SqlAction<T> {
    T run() throws SQLException;
  }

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
          .body(ApiEnvelope.error("SALE_UNAVAILABLE", "Sale service unavailable", tid));
    }
  }
}
