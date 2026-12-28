package cc.ivera.alop.finance.interfaces.rest;

import cc.ivera.alop.finance.application.service.FinanceEnterpriseService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.math.BigDecimal;
import java.math.RoundingMode;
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
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer-facing (C-portal / MiniApp) security deposit endpoints.
 * Enforces strict same-tenant customer ownership isolation via {@code actor.userId()}
 * so a tenant customer can only inspect their own agreement's deposit and top-up shortfall.
 */
@RestController
@RequestMapping("/api/app/v1")
public class AppFinanceV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final FinanceEnterpriseService enterpriseService;

  public AppFinanceV1Controller(FinanceEnterpriseService enterpriseService) {
    this.enterpriseService = Objects.requireNonNull(enterpriseService, "enterpriseService must not be null");
  }

  public record AppSecurityDepositView(
      long id,
      long agreementId,
      String currency,
      BigDecimal requiredAmount,
      BigDecimal receivedAmount,
      BigDecimal deductedAmount,
      BigDecimal refundedAmount,
      BigDecimal availableBalance,
      BigDecimal shortfallAmount,
      String status,
      int version) {}

  public record AppSecurityDepositTxItem(
      long id,
      String transactionType,
      BigDecimal amount,
      String currency,
      Instant occurredAt,
      String reason) {}

  public record AppDepositTxListResponse(List<AppSecurityDepositTxItem> items) {}

  public record AppInvoiceableAllocationItem(
      long allocationId,
      long collectionId,
      String collectionNo,
      long receivableId,
      String receivableNo,
      long agreementId,
      long billId,
      String chargeType,
      LocalDate dueDate,
      String currency,
      BigDecimal allocatedAmount,
      BigDecimal invoicedAmount,
      BigDecimal remainingInvoiceableAmount,
      Instant allocatedAt) {}

  public record AppInvoiceableAllocationListResponse(List<AppInvoiceableAllocationItem> items) {}

  @GetMapping("/security-deposits/{agreementId}")
  public ResponseEntity<ApiEnvelope<AppSecurityDepositView>> getMyDeposit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      FinanceEnterpriseService.SecurityDepositAccountView acct =
          enterpriseService.getSecurityDepositByAgreement(actor.tenantId(), agreementId);
      if (acct.customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("FINANCE_NOT_FOUND", "Security deposit account not found", tid));
      }
      BigDecimal required = acct.requiredAmount() == null ? BigDecimal.ZERO : acct.requiredAmount();
      BigDecimal available = acct.availableBalance() == null ? BigDecimal.ZERO : acct.availableBalance();
      BigDecimal shortfall = "TOP_UP_REQUIRED".equals(acct.status())
          ? required.subtract(available).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
          : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      return ResponseEntity.ok(ApiEnvelope.ok(new AppSecurityDepositView(
          acct.id(),
          acct.agreementId(),
          acct.currency(),
          acct.requiredAmount(),
          acct.receivedAmount(),
          acct.deductedAmount(),
          acct.refundedAmount(),
          acct.availableBalance(),
          shortfall,
          acct.status(),
          acct.version()), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("FINANCE_UNAVAILABLE", "Deposit service unavailable", tid));
    }
  }

  @GetMapping("/security-deposits/{agreementId}/transactions")
  public ResponseEntity<ApiEnvelope<AppDepositTxListResponse>> listMyDepositTransactions(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      FinanceEnterpriseService.SecurityDepositAccountView acct =
          enterpriseService.getSecurityDepositByAgreement(actor.tenantId(), agreementId);
      if (acct.customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("FINANCE_NOT_FOUND", "Security deposit account not found", tid));
      }
      List<AppSecurityDepositTxItem> items = enterpriseService
          .listSecurityDepositTransactionsByAgreement(actor.tenantId(), agreementId)
          .stream()
          .map(tx -> new AppSecurityDepositTxItem(
              tx.id(), tx.transactionType(), tx.amount(), tx.currency(), tx.occurredAt(), tx.reason()))
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(new AppDepositTxListResponse(items), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("FINANCE_UNAVAILABLE", "Deposit service unavailable", tid));
    }
  }

  /**
   * Lists the authenticated tenant customer's own posted allocations with remaining invoiceable quota.
   * Strictly scoped to {@code actor.userId()} (IDOR isolated) and excludes non-taxable deposit liabilities.
   */
  @GetMapping("/finance/invoiceable-allocations")
  public ResponseEntity<ApiEnvelope<AppInvoiceableAllocationListResponse>> listMyInvoiceableAllocations(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      List<AppInvoiceableAllocationItem> items = enterpriseService
          .listCustomerInvoiceableAllocations(actor.tenantId(), actor.userId(), 50)
          .stream()
          .map(v -> new AppInvoiceableAllocationItem(
              v.allocationId(),
              v.collectionId(),
              v.collectionNo(),
              v.receivableId(),
              v.receivableNo(),
              v.agreementId(),
              v.billId(),
              v.chargeType(),
              v.dueDate(),
              v.currency(),
              v.allocatedAmount(),
              v.invoicedAmount(),
              v.remainingInvoiceableAmount(),
              v.allocatedAt()))
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(new AppInvoiceableAllocationListResponse(items), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("FINANCE_UNAVAILABLE", "Invoiceable allocations unavailable", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
