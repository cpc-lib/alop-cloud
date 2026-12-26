package cc.ivera.alop.payment.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import cc.ivera.alop.payment.application.service.PaymentService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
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
  public ResponseEntity<ApiEnvelope<Object>> callback(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody(required = false) CallbackReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiEnvelope.error(
        "ADMIN_CALLBACK_DISABLED",
        "Admin callback endpoint is disabled; use HMAC-verified /api/callback/v1/payments/{channel} or /provider-query",
        tid));
  }

  @RequirePermission("payment:view")
  @GetMapping("/payments/{paymentNo}")
  public ResponseEntity<ApiEnvelope<Object>> getByNo(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.findByPaymentNo(actor.tenantId(), paymentNo)
        .orElseThrow(() -> new BusinessException(PaymentLifecycleService.PAYMENT_NOT_FOUND)));
  }

  @RequirePermission("payment:create")
  @PostMapping("/payments")
  public ResponseEntity<ApiEnvelope<Object>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreatePaymentReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createOrder(
        actor.tenantId(), req.paymentNo(), req.customerId(),
        req.channel(), req.currency(), req.amount(), req.idempotencyKey()));
  }

  @RequirePermission("payment:query-provider")
  @PostMapping("/payments/{paymentNo}/provider-query")
  public ResponseEntity<ApiEnvelope<Object>> queryProvider(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.queryPaymentProvider(actor.tenantId(), paymentNo));
  }

  @RequirePermission("payment:close")
  @PostMapping("/payments/{paymentNo}/close")
  public ResponseEntity<ApiEnvelope<Object>> close(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.closePayment(actor.tenantId(), paymentNo));
  }

  @RequirePermission("payment:view")
  @GetMapping("/payments/{paymentNo}/transactions")
  public ResponseEntity<ApiEnvelope<Object>> listTransactions(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.listTransactions(actor.tenantId(), paymentNo));
  }

  @RequirePermission("payment:refund:apply")
  @PostMapping("/payments/{paymentNo}/refunds")
  public ResponseEntity<ApiEnvelope<Object>> createRefund(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestBody CreateRefundReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.createRefund(
        actor.tenantId(), paymentNo, req.amount(), req.reason()));
  }

  @RequirePermission("payment:view")
  @GetMapping("/refunds/{refundNo}")
  public ResponseEntity<ApiEnvelope<Object>> getRefund(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("refundNo") String refundNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.getRefund(actor.tenantId(), refundNo));
  }

  @RequirePermission("payment:query-provider")
  @PostMapping("/refunds/{refundNo}/provider-query")
  public ResponseEntity<ApiEnvelope<Object>> queryRefundProvider(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("refundNo") String refundNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.queryRefundProvider(actor.tenantId(), refundNo));
  }

  @RequirePermission("payment:merchant:view")
  @GetMapping("/payment-merchants")
  public ResponseEntity<ApiEnvelope<Object>> listMerchants(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> lifecycleService.listMerchants(actor.tenantId()));
  }

  @RequirePermission("payment:merchant:manage")
  @PostMapping("/payment-merchants")
  public ResponseEntity<ApiEnvelope<Object>> createMerchant(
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
          .body(ApiEnvelope.error("PAYMENT_UNAVAILABLE", "Payment dependency unavailable", tid));
    }
  }
}
