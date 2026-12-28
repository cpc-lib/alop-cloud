package cc.ivera.alop.finance.interfaces.rest;

import cc.ivera.alop.finance.application.service.FinanceAllocationService;
import cc.ivera.alop.finance.application.service.FinanceEnterpriseService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Internal Finance endpoints for payment quoting, refund reservation, and invoice quota checks. */
@RestController("financeRestInternalController")
@RequestMapping("/internal/v1")
public class FinanceInternalController {

  private final FinanceAllocationService service;
  private final FinanceEnterpriseService enterpriseService;
  private final InternalTokenVerifier tokenVerifier;
  private final boolean enforceInternalToken;

  public FinanceInternalController(FinanceAllocationService service) {
    this(service, null, "", false);
  }

  @Autowired
  public FinanceInternalController(
      FinanceAllocationService service,
      FinanceEnterpriseService enterpriseService,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this(service, enterpriseService, internalAuthToken, true);
  }

  private FinanceInternalController(
      FinanceAllocationService service,
      FinanceEnterpriseService enterpriseService,
      String internalAuthToken,
      boolean enforceInternalToken) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.enterpriseService = enterpriseService;
    this.tokenVerifier = new InternalTokenVerifier(internalAuthToken);
    this.enforceInternalToken = enforceInternalToken;
  }

  public record QuoteReq(long customerId, List<FinanceAllocationService.PaymentTargetItemCmd> targets) {}

  public record ReserveRefundReq(
      String refundRequestId, long paymentOrderId, long originalPaymentTransactionId,
      long customerId, BigDecimal requestedAmount, String currency, List<Long> allocationIds) {}

  public record ConfirmRefundReq(
      String refundNo, long refundTransactionId, String providerRefundNo, BigDecimal amount) {}

  public record ReasonReq(String reasonCode, String reason) {}

  public record ReserveQuotaReq(long invoiceApplicationId, long allocationId, BigDecimal amount) {}

  public record ReleaseQuotaReq(long invoiceApplicationId) {}

  public record DepositWithdrawStatusReq(
      long tenantId, long withdrawId, String withdrawNo, long depositAccountId,
      String status, BigDecimal amount, String currency, String providerBillNo,
      String failReason, Long reviewerId) {}

  @PostMapping("/payment-targets/quote")
  public ResponseEntity<ApiEnvelope<Object>> quote(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestBody QuoteReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.quotePaymentTargets(tenantId, req.customerId(), req.targets()));
  }

  @PostMapping("/refund-reservations/reserve")
  public ResponseEntity<ApiEnvelope<Object>> reserveRefund(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestBody ReserveRefundReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.reserveRefundAmount(
        tenantId, req.refundRequestId(), req.paymentOrderId(), req.originalPaymentTransactionId(),
        req.customerId(), req.requestedAmount(), req.currency(), req.allocationIds()));
  }

  @PostMapping("/refund-reservations/{reservationNo}/confirm")
  public ResponseEntity<ApiEnvelope<Object>> confirmRefund(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("reservationNo") String reservationNo,
      @RequestBody ConfirmRefundReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.confirmRefundReservation(tenantId, reservationNo, req.amount()));
  }

  @PostMapping("/refund-reservations/{reservationNo}/release")
  public ResponseEntity<ApiEnvelope<Object>> releaseRefund(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("reservationNo") String reservationNo,
      @RequestBody(required = false) ReasonReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.releaseRefundReservation(tenantId, reservationNo));
  }

  @GetMapping("/allocations/{allocationId}/invoice-eligibility")
  public ResponseEntity<ApiEnvelope<Object>> invoiceEligibility(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("allocationId") long allocationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.checkInvoiceEligibility(tenantId, allocationId));
  }

  @PostMapping("/invoice-quota/reserve")
  public ResponseEntity<ApiEnvelope<Object>> reserveQuota(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestBody ReserveQuotaReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    ResponseEntity<ApiEnvelope<Object>> authErr = checkInternalTokenIfConfigured(token, tid);
    if (authErr != null) {
      return authErr;
    }
    return execute(tid, () -> service.reserveInvoiceQuota(
        tenantId, req.invoiceApplicationId(), req.allocationId(), req.amount()));
  }

  @PostMapping("/invoice-quota/release")
  public ResponseEntity<ApiEnvelope<Object>> releaseQuota(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestBody ReleaseQuotaReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    ResponseEntity<ApiEnvelope<Object>> authErr = checkInternalTokenIfConfigured(token, tid);
    if (authErr != null) {
      return authErr;
    }
    return execute(tid, () -> service.releaseInvoiceQuota(tenantId, req.invoiceApplicationId()));
  }

  private ResponseEntity<ApiEnvelope<Object>> checkInternalTokenIfConfigured(String token, String tid) {
    if (!enforceInternalToken) {
      return null;
    }
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INTERNAL_AUTH_NOT_CONFIGURED", "Internal auth token is not configured", tid));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(ApiEnvelope.error("INTERNAL_ACCESS_DENIED", "Invalid internal auth token", tid));
    }
    return null;
  }

  @PostMapping("/security-deposits/withdraw-status")
  public ResponseEntity<ApiEnvelope<FinanceEnterpriseService.WithdrawStatusSyncResult>>
      syncDepositWithdrawStatus(
          @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
          @RequestBody DepositWithdrawStatusReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INTERNAL_AUTH_NOT_CONFIGURED", "Internal auth token is not configured", tid));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(ApiEnvelope.error("INTERNAL_ACCESS_DENIED", "Invalid internal auth token", tid));
    }
    if (enterpriseService == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("FINANCE_UNAVAILABLE", "FinanceEnterpriseService is not configured", tid));
    }
    return execute(tid, () -> enterpriseService.applyDepositWithdrawStatus(
        req.tenantId(), req.depositAccountId(), req.withdrawId(), req.withdrawNo(),
        req.status(), req.amount(), req.currency(), req.providerBillNo(),
        req.failReason(), req.reviewerId()));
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
