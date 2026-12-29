package cc.ivera.alop.payment.interfaces.internal;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal read-only refund outcome query endpoint consumed by {@code alop-finance}
 * {@code HttpPaymentRefundClient} during durable refund-reservation Saga reconciliation.
 */
@RestController
@RequestMapping("/internal/v1/payments/refunds")
public class PaymentRefundStatusInternalController {

  @FunctionalInterface
  interface RefundLookup {
    PaymentLifecycleService.RefundOrderView getRefund(long tenantId, String refundNo) throws SQLException;
  }

  private final RefundLookup refundLookup;
  private final InternalTokenVerifier tokenVerifier;

  @Autowired
  public PaymentRefundStatusInternalController(
      PaymentLifecycleService lifecycleService,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this(Objects.requireNonNull(lifecycleService, "lifecycleService must not be null")::getRefund,
        internalAuthToken);
  }

  PaymentRefundStatusInternalController(RefundLookup refundLookup, String internalAuthToken) {
    this.refundLookup = Objects.requireNonNull(refundLookup, "refundLookup must not be null");
    this.tokenVerifier = new InternalTokenVerifier(internalAuthToken);
  }

  public record RefundOutcomeResponse(
      String refundNo, String status, String outcome, String code, String message) {
    static RefundOutcomeResponse ok(String refundNo, String status, String outcome) {
      return new RefundOutcomeResponse(refundNo, status, outcome, null, null);
    }

    static RefundOutcomeResponse error(String code, String message) {
      return new RefundOutcomeResponse(null, null, "UNKNOWN", code, message);
    }
  }

  @GetMapping("/{refundRequestId}/status")
  public ResponseEntity<RefundOutcomeResponse> queryRefundStatus(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @PathVariable("refundRequestId") String refundRequestId) {
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(RefundOutcomeResponse.error("INTERNAL_AUTH_NOT_CONFIGURED",
              "Internal auth token is not configured"));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(RefundOutcomeResponse.error("INTERNAL_ACCESS_DENIED", "Invalid internal auth token"));
    }
    if (tenantId <= 0 || refundRequestId == null || refundRequestId.isBlank()) {
      return ResponseEntity.badRequest()
          .body(RefundOutcomeResponse.error("INVALID_REQUEST", "tenantId and refundRequestId are required"));
    }
    try {
      PaymentLifecycleService.RefundOrderView refund =
          refundLookup.getRefund(tenantId, refundRequestId.trim());
      String rawStatus = refund.status() == null ? "UNKNOWN" : refund.status().trim().toUpperCase(Locale.ROOT);
      String outcome = mapOutcome(rawStatus);
      return ResponseEntity.ok(RefundOutcomeResponse.ok(refund.refundNo(), rawStatus, outcome));
    } catch (BusinessException ex) {
      int httpStatus = ex.error().httpStatus();
      return ResponseEntity.status(HttpStatus.valueOf(httpStatus))
          .body(new RefundOutcomeResponse(
              refundRequestId.trim(), null, httpStatus == 404 ? "FAILED" : "UNKNOWN",
              ex.error().code(), ex.getMessage()));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(RefundOutcomeResponse.error("PAYMENT_UNAVAILABLE", "Refund status lookup unavailable"));
    }
  }

  static String mapOutcome(String rawStatus) {
    return switch (rawStatus) {
      case "SUCCEEDED", "SUCCESS", "CONFIRMED" -> "CONFIRMED";
      case "FAILED", "CLOSED", "CANCELLED" -> "FAILED";
      default -> "UNKNOWN";
    };
  }
}
