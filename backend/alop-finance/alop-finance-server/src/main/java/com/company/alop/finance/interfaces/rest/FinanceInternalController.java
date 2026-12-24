package com.company.alop.finance.interfaces.rest;

import com.company.alop.finance.application.service.FinanceAllocationService;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.SQLException;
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
  public ResponseEntity<Map<String, Object>> quote(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestBody QuoteReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.quotePaymentTargets(tenantId, req.customerId(), req.targets()));
  }

  @PostMapping("/refund-reservations/reserve")
  public ResponseEntity<Map<String, Object>> reserveRefund(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestBody ReserveRefundReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.reserveRefundAmount(
        tenantId, req.refundRequestId(), req.paymentOrderId(), req.originalPaymentTransactionId(),
        req.customerId(), req.requestedAmount(), req.currency(), req.allocationIds()));
  }

  @PostMapping("/refund-reservations/{reservationNo}/confirm")
  public ResponseEntity<Map<String, Object>> confirmRefund(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("reservationNo") String reservationNo,
      @RequestBody ConfirmRefundReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.confirmRefundReservation(tenantId, reservationNo, req.amount()));
  }

  @PostMapping("/refund-reservations/{reservationNo}/release")
  public ResponseEntity<Map<String, Object>> releaseRefund(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("reservationNo") String reservationNo,
      @RequestBody(required = false) ReasonReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.releaseRefundReservation(tenantId, reservationNo));
  }

  @GetMapping("/allocations/{allocationId}/invoice-eligibility")
  public ResponseEntity<Map<String, Object>> invoiceEligibility(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("allocationId") long allocationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.checkInvoiceEligibility(tenantId, allocationId));
  }

  @PostMapping("/invoice-quota/reserve")
  public ResponseEntity<Map<String, Object>> reserveQuota(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestBody ReserveQuotaReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.reserveInvoiceQuota(
        tenantId, req.invoiceApplicationId(), req.allocationId(), req.amount()));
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
