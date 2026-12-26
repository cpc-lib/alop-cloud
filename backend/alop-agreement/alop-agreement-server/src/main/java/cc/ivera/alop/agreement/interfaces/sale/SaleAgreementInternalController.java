package cc.ivera.alop.agreement.interfaces.sale;

import cc.ivera.alop.agreement.application.sale.SalePresaleService;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Internal read-only check verifying no future active leases conflict with {@code VACANT_DELIVERY} sales. */
@RestController
@RequestMapping("/internal/agreement/v1")
public class SaleAgreementInternalController {

  private final SalePresaleService service;
  private final InternalTokenVerifier tokenVerifier;

  @Autowired
  public SaleAgreementInternalController(
      SalePresaleService service,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.tokenVerifier = new InternalTokenVerifier(internalAuthToken);
  }

  public record FutureLeaseResponse(Boolean hasFutureLease, String code) {}

  @GetMapping("/resource-future-leases")
  public ResponseEntity<FutureLeaseResponse> hasFutureLease(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam("tenantId") long tenantId,
      @RequestParam("resourceUnitId") long resourceUnitId,
      @RequestParam(value = "after", required = false) Instant after) {
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(new FutureLeaseResponse(null, "INTERNAL_AUTH_NOT_CONFIGURED"));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(new FutureLeaseResponse(null, "INTERNAL_ACCESS_DENIED"));
    }
    try {
      boolean conflict = service.hasFutureLease(tenantId, resourceUnitId, after == null ? Instant.now() : after);
      return ResponseEntity.ok(new FutureLeaseResponse(conflict, null));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(new FutureLeaseResponse(null, "AGREEMENT_UNAVAILABLE"));
    }
  }
}
