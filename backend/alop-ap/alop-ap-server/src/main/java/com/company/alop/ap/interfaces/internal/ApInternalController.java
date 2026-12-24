package com.company.alop.ap.interfaces.internal;

import com.company.alop.ap.api.client.ApInternalClient;
import com.company.alop.ap.application.service.ApPayableService;
import com.company.alop.ap.infrastructure.client.DefaultApInternalClient;
import com.company.alop.framework.security.InternalTokenVerifier;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal service-to-service REST endpoints for AP (protected by {@link InternalTokenVerifier},
 * fail-closed 503/403).
 */
@RestController
@RequestMapping("/internal/ap/v1/operations")
public class ApInternalController {
  private final ApInternalClient internalClient;
  private final InternalTokenVerifier tokenVerifier;

  @Autowired
  public ApInternalController(
      ApPayableService payableService,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this(new DefaultApInternalClient(Objects.requireNonNull(payableService, "payableService must not be null")),
        internalAuthToken);
  }

  public ApInternalController(ApInternalClient internalClient, String internalAuthToken) {
    this.internalClient = Objects.requireNonNull(internalClient, "internalClient must not be null");
    this.tokenVerifier = new InternalTokenVerifier(internalAuthToken);
  }

  @PostMapping("/payables")
  public ResponseEntity<?> createSourcePayable(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestBody ApInternalClient.CreateSourcePayableRequest request) {
    ResponseEntity<Map<String, String>> authError = verify(token);
    if (authError != null) {
      return authError;
    }
    if (request == null || request.tenantId() <= 0) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_REQUEST", "message", "tenantId must be positive"));
    }
    ApInternalClient.SourcePayableResult result = internalClient.createSourcePayable(request);
    return ResponseEntity.status(HttpStatus.CREATED).body(result);
  }

  @GetMapping("/payables/{payableId}")
  public ResponseEntity<?> getPayable(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam("tenantId") long tenantId,
      @PathVariable("payableId") long payableId) {
    ResponseEntity<Map<String, String>> authError = verify(token);
    if (authError != null) {
      return authError;
    }
    if (tenantId <= 0 || payableId <= 0) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_REQUEST", "message", "tenantId and payableId must be positive"));
    }
    Optional<ApInternalClient.PayableSummaryDto> found = internalClient.findPayableById(tenantId, payableId);
    return found.<ResponseEntity<?>>map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "AP_PAYABLE_NOT_FOUND", "message", "payable not found")));
  }

  @GetMapping("/payables/{payableId}/outstanding")
  public ResponseEntity<?> getOutstanding(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam("tenantId") long tenantId,
      @PathVariable("payableId") long payableId) {
    ResponseEntity<Map<String, String>> authError = verify(token);
    if (authError != null) {
      return authError;
    }
    if (tenantId <= 0 || payableId <= 0) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_REQUEST", "message", "tenantId and payableId must be positive"));
    }
    Optional<BigDecimal> outstanding = internalClient.findOutstandingAmount(tenantId, payableId);
    return outstanding.<ResponseEntity<?>>map(val -> ResponseEntity.ok(Map.of("payableId", payableId, "outstandingAmount", val)))
        .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "AP_PAYABLE_NOT_FOUND", "message", "payable not found")));
  }

  private ResponseEntity<Map<String, String>> verify(String token) {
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
