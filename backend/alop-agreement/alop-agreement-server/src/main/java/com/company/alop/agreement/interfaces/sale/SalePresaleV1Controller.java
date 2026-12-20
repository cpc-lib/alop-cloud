package com.company.alop.agreement.interfaces.sale;

import com.company.alop.agreement.application.sale.SalePresaleService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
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

  @RequirePermission("agreement:create")
  @PostMapping("/permits")
  public ResponseEntity<Map<String, Object>> createPermit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody PermitReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("id", service.createPermit(
        actor.tenantId(), req.assetId(), req.permitNo(), req.authority(),
        req.approvedArea(), req.approvedUnits(), req.validFrom(), req.validTo())));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/escrow-accounts")
  public ResponseEntity<Map<String, Object>> createEscrow(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody EscrowReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("id", service.createEscrowAccount(
        actor.tenantId(), req.assetId(), req.permitId(), req.bankCode(), req.bankName(),
        req.accountCiphertext(), req.accountMasked(), req.accountType(), req.capAmount(), actor.userId())));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/subscriptions")
  public ResponseEntity<Map<String, Object>> createSubscription(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody SubscriptionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createAndReserveSubscription(
        actor.tenantId(), req.permitId(), req.assetId(), req.customerId(), req.deliveryMode(),
        req.agreedTotalPrice(), req.depositAmount(), req.depositRule(), req.expireAt(),
        req.orgId(), req.teamId(), actor.userId(), req.items()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/contracts/sign")
  public ResponseEntity<Map<String, Object>> signContract(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody SignContractReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createAndSignContractFromSubscription(
        actor.tenantId(), req.subscriptionId(), req.escrowAccountId(), req.paymentMethod(),
        req.downPaymentRatio(), req.landCostDeduction(), req.plannedDeliveryDate(), actor.userId()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/contracts/{contractId}/filing")
  public ResponseEntity<Map<String, Object>> submitFiling(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("contractId") long contractId,
      @RequestBody FilingSubmitReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.submitFiling(
        actor.tenantId(), contractId, req.provider(), req.timeoutUnknown(), actor.userId()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/filings/{filingId}/confirm")
  public ResponseEntity<Map<String, Object>> confirmFiling(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("filingId") long filingId,
      @RequestBody FilingConfirmReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.confirmFilingResult(
        actor.tenantId(), filingId, req.version(), req.status(), req.govFilingNo(), actor.userId()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/contracts/{contractId}/area-settlements")
  public ResponseEntity<Map<String, Object>> settleArea(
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
  public ResponseEntity<Map<String, Object>> completeTitleTransfer(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("contractId") long contractId,
      @RequestBody TitleTransferReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("id", service.completeTitleTransfer(
        actor.tenantId(), contractId, req.deedTaxCleared(), req.maintenanceFundCleared(),
        req.certNo(), actor.userId())));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/cancellations")
  public ResponseEntity<Map<String, Object>> applyCancellation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CancelApplyReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("id", service.applyCancellation(
        actor.tenantId(), req.sourceType(), req.sourceId(), req.reasonCode(),
        actor.userId(), req.refundableAmount(), req.forfeitedDeposit(), req.penaltyAmount())));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/cancellations/{cancelId}/approve")
  public ResponseEntity<Map<String, Object>> approveCancellation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("cancelId") long cancelId,
      @RequestBody CancelApproveReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.approveCancellation(actor.tenantId(), cancelId, req.version(), actor.userId());
      return Map.of("id", cancelId, "status", "APPROVED");
    });
  }

  @FunctionalInterface
  private interface SqlAction<T> {
    T run() throws SQLException;
  }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      if (data != null) {
        body.put("data", data);
      }
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "SALE_UNAVAILABLE", "message", "Sale service unavailable", "traceId", tid));
    }
  }
}
