package cc.ivera.alop.finance.interfaces.rest;

import cc.ivera.alop.finance.application.service.ReconciliationCenterService;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal gate endpoint queried by alop-agreement before transitioning an Agreement to CLOSED.
 * Fails closed when open receivables or CRITICAL reconciliation exceptions remain.
 */
@RestController
@RequestMapping("/internal/finance/v1")
public class FinanceAgreementCloseReadinessController {

  private final ReconciliationCenterService reconciliationCenterService;
  private final InternalTokenVerifier tokenVerifier;

  public FinanceAgreementCloseReadinessController(
      ReconciliationCenterService reconciliationCenterService,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this.reconciliationCenterService = Objects.requireNonNull(
        reconciliationCenterService, "reconciliationCenterService must not be null");
    this.tokenVerifier = new InternalTokenVerifier(internalAuthToken);
  }

  public record CloseReadinessResponse(
      String service, Long tenantId, Long agreementId, Boolean ready,
      Long openReceivableCount, Long openCriticalReconciliationCount,
      List<String> blockers, String code, String message) {
    static CloseReadinessResponse error(String code, String message) {
      return new CloseReadinessResponse(null, null, null, null, null, null, null, code, message);
    }
  }

  @GetMapping("/agreements/{agreementId}/close-readiness")
  public ResponseEntity<CloseReadinessResponse> check(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam(value = "tenantId", defaultValue = "0") long tenantId,
      @PathVariable("agreementId") long agreementId) {
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(CloseReadinessResponse.error("INTERNAL_AUTH_NOT_CONFIGURED", "Internal auth token is not configured"));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(CloseReadinessResponse.error("INTERNAL_ACCESS_DENIED", "Invalid internal auth token"));
    }
    if (tenantId <= 0 || agreementId <= 0) {
      return ResponseEntity.badRequest()
          .body(CloseReadinessResponse.error("INVALID_ARGUMENT", "tenantId and agreementId must be positive"));
    }
    ReconciliationCenterService.AgreementCloseReadiness readiness =
        reconciliationCenterService.checkAgreementCloseReadiness(tenantId, agreementId);
    return ResponseEntity.ok(new CloseReadinessResponse(
        "alop-finance",
        readiness.tenantId(),
        readiness.agreementId(),
        readiness.ready(),
        readiness.openReceivableCount(),
        readiness.openCriticalReconciliationCount(),
        readiness.blockers(),
        null,
        null));
  }
}
