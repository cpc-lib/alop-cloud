package cc.ivera.alop.finance.interfaces.rest;

import cc.ivera.alop.finance.application.service.FinanceAllocationService;
import cc.ivera.alop.finance.application.service.FinanceEnterpriseService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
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
@DataScope(resourceType = "FINANCE")
@RequestMapping("/api/admin/v1")
public class FinanceV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final FinanceAllocationService service;
  private final FinanceEnterpriseService enterpriseService;

  public FinanceV1Controller(
      FinanceAllocationService service, FinanceEnterpriseService enterpriseService) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.enterpriseService = Objects.requireNonNull(enterpriseService, "enterpriseService must not be null");
  }

  public record AllocateReq(
      long collectionId, int collectionVersion, long receivableId, int receivableVersion,
      BigDecimal amount, String currency) {}

  public record ReverseAllocationReq(String reasonCode, String reason) {}

  public record RunReconciliationReq(String channel, LocalDate statementDate) {}

  public record SettleDepositReq(
      int version, List<FinanceEnterpriseService.DepositDeductionItemCmd> deductions,
      Boolean refundRemaining, String reason) {}

  public record CreateDepositWithdrawReq(
      BigDecimal amount, String channel, String payeeName, String payeeAccount,
      String payeeBankName, String credentialRef, String reason) {}

  public record RenewalDepositCarryoverReq(
      long sourceAgreementId, long targetAgreementId, BigDecimal newRequiredAmount,
      BigDecimal carryoverAmountOverride, Boolean createTopUpReceivable,
      LocalDate topUpDueDate, String reason) {}

  public record DepositTopUpReceiptReq(
      int version, BigDecimal amount, String paymentRef, String reason) {}

  public record DeductDepositReq(long receivableId, BigDecimal amount, String reason, int version) {}

  public record RefundDepositReq(BigDecimal amount, String reason, int version) {}

  public record ClaimUnidentifiedReq(
      long customerId, Long agreementId, String claimReason, Integer version) {}

  public record RefundUnidentifiedReq(BigDecimal amount, String reason, int version) {}

  public record ReopenUnidentifiedReq(String reason, int version) {}

  public record ItemsResponse<T>(List<T> items) {}

  public record AllocationIdResponse(long allocationId) {}

  public record ReversalIdResponse(long reversalId) {}

  @RequirePermission("finance:receivable:view")
  @GetMapping("/receivables")
  public ResponseEntity<ApiEnvelope<ItemsResponse<?>>> listReceivables(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "customerId", required = false) Long customerId,
      @RequestParam(value = "agreementId", required = false) Long agreementId,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        service.listReceivables(actor.tenantId(), customerId, agreementId, status)));
  }

  @RequirePermission("finance:manual-collection")
  @PostMapping({"/finance/allocations", "/collections/{collectionId}/allocations"})
  public ResponseEntity<ApiEnvelope<AllocationIdResponse>> allocate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable(value = "collectionId", required = false) Long collectionId,
      @RequestBody AllocateReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long colId = collectionId != null ? collectionId : req.collectionId();
    return execute(traceId, () -> new AllocationIdResponse(service.allocateAndPostLedger(
        actor.tenantId(), colId, req.collectionVersion(),
        req.receivableId(), req.receivableVersion(), req.amount(), req.currency(), actor.userId())));
  }

  @RequirePermission("finance:allocation:reverse")
  @PostMapping("/allocations/{allocationId}/reverse")
  public ResponseEntity<ApiEnvelope<ReversalIdResponse>> reverseAllocation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("allocationId") long allocationId,
      @RequestBody ReverseAllocationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ReversalIdResponse(
        service.reverseAllocation(actor.tenantId(), allocationId, req.reason(), actor.userId())));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/reconciliation/batches")
  public ResponseEntity<ApiEnvelope<Object>> runReconciliation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody RunReconciliationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.runReconciliationBatch(
        actor.tenantId(), req.channel(), req.statementDate()));
  }

  @RequirePermission("finance:deposit:view")
  @GetMapping("/security-deposits/{agreementId}")
  public ResponseEntity<ApiEnvelope<Object>> getSecurityDeposit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.getSecurityDepositByAgreement(actor.tenantId(), agreementId));
  }

  @RequirePermission("finance:deposit:view")
  @GetMapping("/security-deposits/{agreementId}/transactions")
  public ResponseEntity<ApiEnvelope<ItemsResponse<FinanceEnterpriseService.SecurityDepositTransactionView>>>
      listSecurityDepositTransactions(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        enterpriseService.listSecurityDepositTransactionsByAgreement(actor.tenantId(), agreementId)));
  }

  @RequirePermission("finance:deposit:settle")
  @PostMapping("/security-deposits/{agreementId}/settle")
  public ResponseEntity<ApiEnvelope<Object>> settleSecurityDeposit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody SettleDepositReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    boolean refundRem = req.refundRemaining() == null || req.refundRemaining();
    return execute(traceId, () -> enterpriseService.settleSecurityDeposit(
        actor.tenantId(), agreementId, req.version(), req.deductions(), refundRem, req.reason(), actor.userId()));
  }

  @RequirePermission("finance:deposit:refund")
  @PostMapping("/security-deposits/{agreementId}/create-withdraw")
  public ResponseEntity<ApiEnvelope<FinanceEnterpriseService.DepositWithdrawOrderResult>> createDepositWithdraw(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody(required = false) CreateDepositWithdrawReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    CreateDepositWithdrawReq safeReq = req != null
        ? req : new CreateDepositWithdrawReq(null, null, null, null, null, null, null);
    return execute(traceId, () -> enterpriseService.createDepositWithdrawOrder(
        actor.tenantId(), agreementId, safeReq.amount(), safeReq.channel(),
        safeReq.payeeName(), safeReq.payeeAccount(), safeReq.payeeBankName(),
        safeReq.credentialRef(), safeReq.reason(), actor.userId()));
  }

  @RequirePermission("finance:deposit:settle")
  @PostMapping("/security-deposits/renewal-carryover")
  public ResponseEntity<ApiEnvelope<FinanceEnterpriseService.RenewalDepositCarryoverResult>> renewalCarryover(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody RenewalDepositCarryoverReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    boolean createTopUp = req.createTopUpReceivable() == null || req.createTopUpReceivable();
    return execute(traceId, () -> enterpriseService.carryoverDepositForRenewal(
        actor.tenantId(), req.sourceAgreementId(), req.targetAgreementId(),
        req.newRequiredAmount(), req.carryoverAmountOverride(), createTopUp,
        req.topUpDueDate(), req.reason(), actor.userId()));
  }

  @RequirePermission("finance:deposit:settle")
  @PostMapping("/security-deposits/{agreementId}/top-up-receipt")
  public ResponseEntity<ApiEnvelope<FinanceEnterpriseService.DepositTopUpReceiptResult>> recordTopUpReceipt(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody DepositTopUpReceiptReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.recordDepositTopUpReceipt(
        actor.tenantId(), agreementId, req.version(), req.amount(),
        req.paymentRef(), req.reason(), actor.userId()));
  }

  @RequirePermission("finance:deposit:settle")
  @PostMapping("/finance/security-deposits/{id}/deduct")
  public ResponseEntity<ApiEnvelope<Object>> deductSecurityDeposit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestBody DeductDepositReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.deductSecurityDeposit(
        actor.tenantId(), id, req.receivableId(), req.amount(), req.reason(), req.version(), actor.userId()));
  }

  @RequirePermission("finance:deposit:refund")
  @PostMapping("/finance/security-deposits/{id}/refund")
  public ResponseEntity<ApiEnvelope<Object>> refundSecurityDeposit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestBody RefundDepositReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.refundSecurityDeposit(
        actor.tenantId(), id, req.amount(), req.reason(), req.version(), actor.userId()));
  }

  @RequirePermission("finance:unidentified:view")
  @GetMapping("/finance/unidentified-collections")
  public ResponseEntity<ApiEnvelope<ItemsResponse<?>>> listUnidentified(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "pageNo", defaultValue = "1") int pageNo,
      @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        enterpriseService.listUnidentifiedCollections(actor.tenantId(), status, pageNo, pageSize)));
  }

  @RequirePermission("finance:unidentified:claim")
  @PostMapping("/finance/unidentified-collections/{id}/claim")
  public ResponseEntity<ApiEnvelope<Object>> claimUnidentified(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestBody ClaimUnidentifiedReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.claimUnidentifiedCollection(
        actor.tenantId(), id, req.customerId(), req.agreementId(), req.claimReason(),
        req.version(), actor.userId()));
  }

  @RequirePermission("finance:unidentified:refund")
  @PostMapping("/finance/unidentified-collections/{id}/refund")
  public ResponseEntity<ApiEnvelope<Object>> refundUnidentified(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestBody RefundUnidentifiedReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.refundUnidentifiedCollection(
        actor.tenantId(), id, req.amount(), req.reason(), req.version()));
  }

  @RequirePermission("finance:unidentified:claim")
  @PostMapping("/finance/unidentified-collections/{id}/reopen")
  public ResponseEntity<ApiEnvelope<Object>> reopenUnidentified(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestBody ReopenUnidentifiedReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.reopenUnidentifiedCollection(
        actor.tenantId(), id, req.reason(), req.version()));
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
          .body(ApiEnvelope.error("FINANCE_UNAVAILABLE", "Finance dependency unavailable", tid));
    }
  }
}
