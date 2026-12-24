package com.company.alop.finance.interfaces.rest;

import com.company.alop.finance.application.service.ReconciliationCenterService;
import com.company.alop.framework.security.InternalTokenVerifier;
import java.util.LinkedHashMap;
import java.util.Map;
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

  @GetMapping("/agreements/{agreementId}/close-readiness")
  public ResponseEntity<Map<String, Object>> check(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam(value = "tenantId", defaultValue = "0") long tenantId,
      @PathVariable("agreementId") long agreementId) {
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INTERNAL_AUTH_NOT_CONFIGURED", "message", "Internal auth token is not configured"));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(Map.of("code", "INTERNAL_ACCESS_DENIED", "message", "Invalid internal auth token"));
    }
    if (tenantId <= 0 || agreementId <= 0) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", "tenantId and agreementId must be positive"));
    }
    ReconciliationCenterService.AgreementCloseReadiness readiness =
        reconciliationCenterService.checkAgreementCloseReadiness(tenantId, agreementId);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("service", "alop-finance");
    body.put("tenantId", readiness.tenantId());
    body.put("agreementId", readiness.agreementId());
    body.put("ready", readiness.ready());
    body.put("openReceivableCount", readiness.openReceivableCount());
    body.put("openCriticalReconciliationCount", readiness.openCriticalReconciliationCount());
    body.put("blockers", readiness.blockers());
    return ResponseEntity.ok(body);
  }
}
