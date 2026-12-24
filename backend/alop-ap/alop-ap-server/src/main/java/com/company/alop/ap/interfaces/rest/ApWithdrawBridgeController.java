package com.company.alop.ap.interfaces.rest;

import com.company.alop.ap.application.service.PaymentWithdrawBridgePort;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bridges approved AP payment requests (external technician commissions / owner settlements)
 * into alop-payment withdraw_order records.
 */
@RestController
@DataScope(resourceType = "AP")
@RequestMapping("/api/admin/v1/ap/payment-requests")
public class ApWithdrawBridgeController {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final PaymentWithdrawBridgePort bridgePort;

  public ApWithdrawBridgeController(PaymentWithdrawBridgePort bridgePort) {
    this.bridgePort = Objects.requireNonNull(bridgePort, "bridgePort must not be null");
  }

  public record CreateWithdrawFromApReq(
      long applicantUserId,
      String sourceType,
      String channel,
      String merchantMode,
      String credentialRef,
      BigDecimal amount,
      String currency,
      String payeeName,
      String payeeAccount,
      String payeeBankName) {}

  @RequirePermission("ap:payout:execute")
  @PostMapping("/{requestId}/create-withdraw")
  public ResponseEntity<Map<String, Object>> createWithdraw(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("requestId") long requestId,
      @RequestBody CreateWithdrawFromApReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      String withdrawNo = "AP-WD-" + requestId;
      PaymentWithdrawBridgePort.CreateWithdrawBridgeRes res = bridgePort.createWithdrawOrder(
          new PaymentWithdrawBridgePort.CreateWithdrawBridgeReq(
              actor.tenantId(),
              req.applicantUserId(),
              withdrawNo,
              req.sourceType() != null && !req.sourceType().isBlank() ? req.sourceType() : "TECHNICIAN_COMMISSION",
              requestId,
              req.channel() != null && !req.channel().isBlank() ? req.channel() : "WECHAT_TRANSFER",
              req.merchantMode() != null && !req.merchantMode().isBlank() ? req.merchantMode() : "TENANT_DIRECT",
              req.credentialRef(),
              req.amount(),
              req.currency() != null && !req.currency().isBlank() ? req.currency() : "CNY",
              req.payeeName(),
              req.payeeAccount(),
              req.payeeBankName()));
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      body.put("data", res);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    }
  }
}
