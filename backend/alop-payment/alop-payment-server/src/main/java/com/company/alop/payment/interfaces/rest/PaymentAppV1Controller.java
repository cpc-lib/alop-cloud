package com.company.alop.payment.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.payment.application.service.PaymentLifecycleService;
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
  public ResponseEntity<Map<String, Object>> createPayment(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
      @RequestBody AppCreatePaymentReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    long customerId = actor != null ? actor.userId() : 0L;
    return execute(traceId, () -> lifecycleService.createPaymentIntent(
        tenantId, customerId, req.paymentMethod(), req.expectedTotalAmount(), idempotencyKey, req.targets()));
  }

  @GetMapping("/{paymentNo}")
  public ResponseEntity<Map<String, Object>> getPayment(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    return execute(traceId, () -> lifecycleService.getPaymentDetail(tenantId, paymentNo));
  }

  @PostMapping("/{paymentNo}/attempts")
  public ResponseEntity<Map<String, Object>> createAttempt(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @PathVariable("paymentNo") String paymentNo,
      @RequestBody AppCreateAttemptReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    return execute(traceId, () -> lifecycleService.createPaymentAttempt(tenantId, paymentNo, req.paymentMethod()));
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
