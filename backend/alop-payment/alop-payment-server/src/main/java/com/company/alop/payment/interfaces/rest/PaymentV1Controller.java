package com.company.alop.payment.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.payment.application.service.PaymentLifecycleService;
import com.company.alop.payment.application.service.PaymentService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "PAYMENT")
@RequestMapping("/api/admin/v1")
public class PaymentV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final PaymentService service;
  private final PaymentLifecycleService lifecycleService;

  public PaymentV1Controller(PaymentService service, PaymentLifecycleService lifecycleService) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService must not be null");
  }

  public record CreatePaymentReq(
      String paymentNo, long customerId, String channel, String currency, BigDecimal amount, String idempotencyKey) {}
  public record CallbackReq(
      String paymentNo, String channel, String channelTradeNo, BigDecimal amount,
      String currency, boolean signatureValid, String bodyHash) {}
  public record CreateRefundReq(BigDecimal amount, String reasonCode, String reason) {}
  public record CreateMerchantReq(
      String channel, String merchantMode, String merchantId, String appId,
      String credentialRef, String certificateRef, Instant effectiveFrom, Instant effectiveTo) {}

  @RequirePermission("payment:query-provider")
  @PostMapping("/payments/callback")
  public ResponseEntity<Map<String, Object>> callback(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody(required = false) CallbackReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
        "code", "ADMIN_CALLBACK_DISABLED",
        "message", "Admin callback endpoint is disabled; use HMAC-verified /api/callback/v1/payments/{channel} or /provider-query",
        "traceId", tid));
  }

  @RequirePermission("payment:view")
  @GetMapping("/payments/{paymentNo}")
  public ResponseEntity<Map<String, Object>> getByNo(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.findByPaymentNo(actor.tenantId(), paymentNo)
        .orElseThrow(() -> new BusinessException(PaymentLifecycleService.PAYMENT_NOT_FOUND)));
  }

  @RequirePermission("payment:create")
  @PostMapping("/payments")
  public ResponseEntity<Map<String, Object>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreatePaymentReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createOrder(
        actor.tenantId(), req.paymentNo(), req.customerId(),
        req.channel(), req.currency(), req.amount(), req.idempotencyKey()));
  }

  @RequirePermission("payment:query-provider")
  @PostMapping("/payments/{paymentNo}/provider-query")
  public ResponseEntity<Map<String, Object>> queryProvider(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.queryPaymentProvider(actor.tenantId(), paymentNo));
  }

  @RequirePermission("payment:close")
  @PostMapping("/payments/{paymentNo}/close")
  public ResponseEntity<Map<String, Object>> close(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.closePayment(actor.tenantId(), paymentNo));
  }

  @RequirePermission("payment:view")
  @GetMapping("/payments/{paymentNo}/transactions")
  public ResponseEntity<Map<String, Object>> listTransactions(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.listTransactions(actor.tenantId(), paymentNo));
  }

  @RequirePermission("payment:refund:apply")
  @PostMapping("/payments/{paymentNo}/refunds")
  public ResponseEntity<Map<String, Object>> createRefund(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestBody CreateRefundReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.createRefund(
        actor.tenantId(), paymentNo, req.amount(), req.reason()));
  }

  @RequirePermission("payment:view")
  @GetMapping("/refunds/{refundNo}")
  public ResponseEntity<Map<String, Object>> getRefund(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("refundNo") String refundNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.getRefund(actor.tenantId(), refundNo));
  }

  @RequirePermission("payment:query-provider")
  @PostMapping("/refunds/{refundNo}/provider-query")
  public ResponseEntity<Map<String, Object>> queryRefundProvider(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("refundNo") String refundNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.queryRefundProvider(actor.tenantId(), refundNo));
  }

  @RequirePermission("payment:merchant:view")
  @GetMapping("/payment-merchants")
  public ResponseEntity<Map<String, Object>> listMerchants(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.listMerchants(actor.tenantId()));
  }

  @RequirePermission("payment:merchant:manage")
  @PostMapping("/payment-merchants")
  public ResponseEntity<Map<String, Object>> createMerchant(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateMerchantReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.createMerchant(
        actor.tenantId(), req.channel(), req.merchantMode(), req.merchantId(),
        req.appId(), req.credentialRef(), req.certificateRef(),
        req.effectiveFrom(), req.effectiveTo(), actor.userId()));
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
          .body(Map.of("code", "PAYMENT_UNAVAILABLE", "message", "Payment dependency unavailable", "traceId", tid));
    }
  }
}
