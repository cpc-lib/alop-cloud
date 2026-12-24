package com.company.alop.payment.interfaces.internal;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.security.InternalTokenVerifier;
import com.company.alop.payment.application.service.WithdrawOrderService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal mTLS/token-verified withdraw APIs for:
 * 1. alop-ap creating withdraw_order entries for TECHNICIAN_COMMISSION / OWNER_SETTLEMENT
 * 2. alop-finance fetching read-only withdraw_order snapshots for T+1 payout reconciliation
 */
@RestController
@RequestMapping("/internal/payment/v1/withdraws")
public class WithdrawInternalController {

  private final WithdrawOrderService service;
  private final InternalTokenVerifier tokenVerifier;

  public WithdrawInternalController(
      WithdrawOrderService service,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.tokenVerifier = new InternalTokenVerifier(internalAuthToken);
  }

  public record InternalCreateWithdrawReq(
      long tenantId,
      long applicantUserId,
      WithdrawOrderService.CreateWithdrawCmd cmd) {}

  @PostMapping
  public ResponseEntity<Map<String, Object>> createFromAp(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestBody InternalCreateWithdrawReq req) {
    ResponseEntity<Map<String, Object>> denied = verifyToken(token);
    if (denied != null) {
      return denied;
    }
    try {
      WithdrawOrderService.WithdrawOrderView view =
          service.createWithdrawRequest(req.tenantId(), req.applicantUserId(), req.cmd());
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "data", view));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage()));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage()));
    }
  }

  @GetMapping
  public ResponseEntity<Map<String, Object>> listForReconciliation(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam("tenantId") long tenantId,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "100") int limit) {
    ResponseEntity<Map<String, Object>> denied = verifyToken(token);
    if (denied != null) {
      return denied;
    }
    List<WithdrawOrderService.WithdrawOrderView> items =
        service.listAllWithdraws(tenantId, status, limit);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "0");
    body.put("message", "success");
    body.put("data", Map.of("items", items));
    return ResponseEntity.ok(body);
  }

  private ResponseEntity<Map<String, Object>> verifyToken(String token) {
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INTERNAL_AUTH_NOT_CONFIGURED", "message", "Internal auth token is not configured"));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(Map.of("code", "INTERNAL_ACCESS_DENIED", "message", "Invalid internal auth token"));
    }
    return null;
  }
}
