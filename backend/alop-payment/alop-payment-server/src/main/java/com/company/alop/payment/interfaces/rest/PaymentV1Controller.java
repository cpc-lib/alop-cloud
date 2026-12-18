package com.company.alop.payment.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.payment.application.service.PaymentService;
import java.math.BigDecimal;
import java.sql.SQLException;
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
@RequestMapping("/api/admin/v1/payments")
public class PaymentV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final PaymentService service;

  public PaymentV1Controller(PaymentService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreatePaymentReq(
      String paymentNo, long customerId, String channel, String currency, BigDecimal amount, String idempotencyKey) {}
  public record CallbackReq(
      String paymentNo, String channel, String channelTradeNo, BigDecimal amount,
      String currency, boolean signatureValid, String bodyHash) {}

  @RequirePermission("payment:query-provider")
  @PostMapping("/callback")
  public ResponseEntity<Map<String, Object>> callback(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CallbackReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      String res = service.processCallback(actor.tenantId(), req.paymentNo(), req.channel(),
          req.channelTradeNo(), req.amount(), req.currency(), req.signatureValid(), req.bodyHash());
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", Map.of("result", res)));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "PAYMENT_UNAVAILABLE", "message", "Payment dependency unavailable", "traceId", tid));
    }
  }

  @RequirePermission("payment:view")
  @GetMapping("/{paymentNo}")
  public ResponseEntity<Map<String, Object>> getByNo(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("paymentNo") String paymentNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = service.findByPaymentNo(actor.tenantId(), paymentNo)
          .orElseThrow(() -> new BusinessException(com.company.alop.framework.common.error.CommonErrors.TENANT_ACCESS_DENIED));
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", data));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "PAYMENT_UNAVAILABLE", "message", "Payment dependency unavailable", "traceId", tid));
    }
  }

  @RequirePermission("payment:create")
  @PostMapping
  public ResponseEntity<Map<String, Object>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreatePaymentReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = service.createOrder(actor.tenantId(), req.paymentNo(), req.customerId(),
          req.channel(), req.currency(), req.amount(), req.idempotencyKey());
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid); body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "PAYMENT_UNAVAILABLE", "message", "Payment dependency unavailable", "traceId", tid));
    }
  }
}
