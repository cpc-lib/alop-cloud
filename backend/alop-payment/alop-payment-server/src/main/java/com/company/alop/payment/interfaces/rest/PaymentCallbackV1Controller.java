package com.company.alop.payment.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.payment.application.service.PaymentLifecycleService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Provider-signed callback endpoints (/api/callback/v1/payments|refunds/{channel}). */
@RestController
@RequestMapping("/api/callback/v1")
public class PaymentCallbackV1Controller {

  private final PaymentLifecycleService lifecycleService;

  public PaymentCallbackV1Controller(PaymentLifecycleService lifecycleService) {
    this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService must not be null");
  }

  public record PaymentCbReq(
      String paymentNo, String channelTradeNo, BigDecimal amount, String currency,
      boolean signatureValid, String bodyHash) {}

  public record RefundCbReq(
      String refundNo, String providerRefundNo, BigDecimal amount,
      boolean signatureValid, String bodyHash) {}

  @PostMapping("/payments/{channel}")
  public ResponseEntity<Map<String, Object>> paymentCallback(
      @PathVariable("channel") String channel,
      @RequestBody PaymentCbReq req) {
    try {
      return ResponseEntity.ok(lifecycleService.handlePaymentCallback(
          channel, req.paymentNo(), req.channelTradeNo(), req.amount(), req.currency(),
          req.signatureValid(), req.bodyHash()));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage()));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "PAYMENT_UNAVAILABLE", "message", "Callback dependency unavailable"));
    }
  }

  @PostMapping("/refunds/{channel}")
  public ResponseEntity<Map<String, Object>> refundCallback(
      @PathVariable("channel") String channel,
      @RequestBody RefundCbReq req) {
    try {
      return ResponseEntity.ok(lifecycleService.handleRefundCallback(
          channel, req.refundNo(), req.providerRefundNo(), req.amount(),
          req.signatureValid(), req.bodyHash()));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage()));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "PAYMENT_UNAVAILABLE", "message", "Callback dependency unavailable"));
    }
  }
}
