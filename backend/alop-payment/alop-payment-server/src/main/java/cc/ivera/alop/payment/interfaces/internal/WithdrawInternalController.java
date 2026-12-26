package cc.ivera.alop.payment.interfaces.internal;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import cc.ivera.alop.payment.application.service.WithdrawOrderService;
import java.util.List;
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

  public record ItemsResponse<T>(List<T> items) {}

  @PostMapping
  public ResponseEntity<ApiEnvelope<WithdrawOrderService.WithdrawOrderView>> createFromAp(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestBody InternalCreateWithdrawReq req) {
    ResponseEntity<ApiEnvelope<WithdrawOrderService.WithdrawOrderView>> denied = verifyToken(token);
    if (denied != null) {
      return denied;
    }
    try {
      WithdrawOrderService.WithdrawOrderView view =
          service.createWithdrawRequest(req.tenantId(), req.applicantUserId(), req.cmd());
      return ResponseEntity.ok(ApiEnvelope.ok(view, null));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), null));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), null));
    }
  }

  @GetMapping
  public ResponseEntity<ApiEnvelope<ItemsResponse<WithdrawOrderService.WithdrawOrderView>>> listForReconciliation(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam("tenantId") long tenantId,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "100") int limit) {
    ResponseEntity<ApiEnvelope<ItemsResponse<WithdrawOrderService.WithdrawOrderView>>> denied = verifyToken(token);
    if (denied != null) {
      return denied;
    }
    List<WithdrawOrderService.WithdrawOrderView> items =
        service.listAllWithdraws(tenantId, status, limit);
    return ResponseEntity.ok(ApiEnvelope.ok(new ItemsResponse<>(items), null));
  }

  private <T> ResponseEntity<ApiEnvelope<T>> verifyToken(String token) {
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INTERNAL_AUTH_NOT_CONFIGURED", "Internal auth token is not configured", null));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(ApiEnvelope.error("INTERNAL_ACCESS_DENIED", "Invalid internal auth token", null));
    }
    return null;
  }
}
