package cc.ivera.alop.finance.interfaces.rest;

import cc.ivera.alop.finance.application.service.FinanceAllocationService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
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

  public FinanceInternalController(FinanceAllocationService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record QuoteReq(long customerId, List<FinanceAllocationService.PaymentTargetItemCmd> targets) {}

  public record ReserveRefundReq(
      String refundRequestId, long paymentOrderId, long originalPaymentTransactionId,
      long customerId, BigDecimal requestedAmount, String currency, List<Long> allocationIds) {}

  public record ConfirmRefundReq(
      String refundNo, long refundTransactionId, String providerRefundNo, BigDecimal amount) {}

  public record ReasonReq(String reasonCode, String reason) {}

  public record ReserveQuotaReq(long invoiceApplicationId, long allocationId, BigDecimal amount) {}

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
      @RequestBody ReserveQuotaReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.reserveInvoiceQuota(
        tenantId, req.invoiceApplicationId(), req.allocationId(), req.amount()));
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
