package cc.ivera.alop.payment.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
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
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** App-portal payment intent, status, and attempt endpoints (/api/app/v1/payments). */
@RestController
@RequestMapping("/api/app/v1/payments")
public class PaymentAppV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final PaymentLifecycleService lifecycleService;

  public PaymentAppV1Controller(PaymentLifecycleService lifecycleService) {
    this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService must not be null");
  }

  public record AppCreatePaymentReq(
      List<PaymentLifecycleService.BusinessTargetCmd> targets,
      String paymentMethod, BigDecimal expectedTotalAmount, String subject, String returnUrl) {}

  public record AppCreateAttemptReq(String paymentMethod, String returnUrl) {}

  @PostMapping
  public ResponseEntity<ApiEnvelope<Object>> createPayment(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
      @RequestBody AppCreatePaymentReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long tenantId = actor.tenantId();
    long customerId = actor.userId();
    return execute(traceId, () -> lifecycleService.createPaymentIntent(
        tenantId, customerId, req.paymentMethod(), req.expectedTotalAmount(), idempotencyKey, req.targets()));
  }

  @GetMapping("/{paymentNo}")
  public ResponseEntity<ApiEnvelope<PaymentLifecycleService.PaymentOrderDetailView>> getPayment(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long tenantId = actor.tenantId();
    return execute(traceId, () -> {
      var detail = lifecycleService.getPaymentDetail(tenantId, paymentNo);
      if (detail.customerId() != actor.userId()) {
        throw new BusinessException(PaymentLifecycleService.PAYMENT_NOT_FOUND);
      }
      return detail;
    });
  }

  @PostMapping("/{paymentNo}/attempts")
  public ResponseEntity<ApiEnvelope<Object>> createAttempt(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestBody AppCreateAttemptReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long tenantId = actor.tenantId();
    return execute(traceId, () -> {
      var detail = lifecycleService.getPaymentDetail(tenantId, paymentNo);
      if (detail.customerId() != actor.userId()) {
        throw new BusinessException(PaymentLifecycleService.PAYMENT_NOT_FOUND);
      }
      return lifecycleService.createPaymentAttempt(tenantId, paymentNo, req.paymentMethod());
    });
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
