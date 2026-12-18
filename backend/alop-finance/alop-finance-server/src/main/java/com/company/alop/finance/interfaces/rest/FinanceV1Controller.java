package com.company.alop.finance.interfaces.rest;

import com.company.alop.finance.application.service.FinanceAllocationService;
import com.company.alop.finance.application.service.FinanceEnterpriseService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

  public record DeductDepositReq(long receivableId, BigDecimal amount, String reason, int version) {}

  public record RefundDepositReq(BigDecimal amount, String reason, int version) {}

  public record ClaimUnidentifiedReq(
      long customerId, Long agreementId, String claimReason, Integer version) {}

  public record RefundUnidentifiedReq(BigDecimal amount, String reason, int version) {}

  public record ReopenUnidentifiedReq(String reason, int version) {}

  @RequirePermission("finance:receivable:view")
  @GetMapping("/receivables")
  public ResponseEntity<Map<String, Object>> listReceivables(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "customerId", required = false) Long customerId,
      @RequestParam(value = "agreementId", required = false) Long agreementId,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items",
        service.listReceivables(actor.tenantId(), customerId, agreementId, status)));
  }

  @RequirePermission("finance:manual-collection")
  @PostMapping({"/finance/allocations", "/collections/{collectionId}/allocations"})
  public ResponseEntity<Map<String, Object>> allocate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable(value = "collectionId", required = false) Long collectionId,
      @RequestBody AllocateReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long colId = collectionId != null ? collectionId : req.collectionId();
    return execute(traceId, () -> Map.of("allocationId", service.allocateAndPostLedger(
        actor.tenantId(), colId, req.collectionVersion(),
        req.receivableId(), req.receivableVersion(), req.amount(), req.currency(), actor.userId())));
  }

  @RequirePermission("finance:allocation:reverse")
  @PostMapping("/allocations/{allocationId}/reverse")
  public ResponseEntity<Map<String, Object>> reverseAllocation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("allocationId") long allocationId,
      @RequestBody ReverseAllocationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("reversalId",
        service.reverseAllocation(actor.tenantId(), allocationId, req.reason(), actor.userId())));
  }

  @RequirePermission("reconciliation:handle")
  @PostMapping("/reconciliation/batches")
  public ResponseEntity<Map<String, Object>> runReconciliation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody RunReconciliationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.runReconciliationBatch(
        actor.tenantId(), req.channel(), req.statementDate()));
  }

  @RequirePermission("finance:deposit:view")
  @GetMapping("/security-deposits/{agreementId}")
  public ResponseEntity<Map<String, Object>> getSecurityDeposit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.getSecurityDepositByAgreement(actor.tenantId(), agreementId));
  }

  @RequirePermission("finance:deposit:settle")
  @PostMapping("/security-deposits/{agreementId}/settle")
  public ResponseEntity<Map<String, Object>> settleSecurityDeposit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody SettleDepositReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    boolean refundRem = req.refundRemaining() == null || req.refundRemaining();
    return execute(traceId, () -> enterpriseService.settleSecurityDeposit(
        actor.tenantId(), agreementId, req.version(), req.deductions(), refundRem, req.reason(), actor.userId()));
  }

  @RequirePermission("finance:deposit:settle")
  @PostMapping("/finance/security-deposits/{id}/deduct")
  public ResponseEntity<Map<String, Object>> deductSecurityDeposit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestBody DeductDepositReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.deductSecurityDeposit(
        actor.tenantId(), id, req.receivableId(), req.amount(), req.reason(), req.version(), actor.userId()));
  }

  @RequirePermission("finance:deposit:refund")
  @PostMapping("/finance/security-deposits/{id}/refund")
  public ResponseEntity<Map<String, Object>> refundSecurityDeposit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestBody RefundDepositReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.refundSecurityDeposit(
        actor.tenantId(), id, req.amount(), req.reason(), req.version(), actor.userId()));
  }

  @RequirePermission("finance:unidentified:view")
  @GetMapping("/finance/unidentified-collections")
  public ResponseEntity<Map<String, Object>> listUnidentified(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "pageNo", defaultValue = "1") int pageNo,
      @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items",
        enterpriseService.listUnidentifiedCollections(actor.tenantId(), status, pageNo, pageSize)));
  }

  @RequirePermission("finance:unidentified:claim")
  @PostMapping("/finance/unidentified-collections/{id}/claim")
  public ResponseEntity<Map<String, Object>> claimUnidentified(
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
  public ResponseEntity<Map<String, Object>> refundUnidentified(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestBody RefundUnidentifiedReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.refundUnidentifiedCollection(
        actor.tenantId(), id, req.amount(), req.reason(), req.version()));
  }

  @RequirePermission("finance:unidentified:claim")
  @PostMapping("/finance/unidentified-collections/{id}/reopen")
  public ResponseEntity<Map<String, Object>> reopenUnidentified(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestBody ReopenUnidentifiedReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> enterpriseService.reopenUnidentifiedCollection(
        actor.tenantId(), id, req.reason(), req.version()));
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
      if (data != null) body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "FINANCE_UNAVAILABLE", "message", "Finance dependency unavailable", "traceId", tid));
    }
  }
}
