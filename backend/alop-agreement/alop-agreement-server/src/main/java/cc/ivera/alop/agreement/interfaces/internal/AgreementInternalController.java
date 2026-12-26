package cc.ivera.alop.agreement.interfaces.internal;

import cc.ivera.alop.agreement.api.dto.AgreementClosureReadinessDto;
import cc.ivera.alop.agreement.api.dto.AgreementPartyDto;
import cc.ivera.alop.agreement.api.dto.AgreementView;
import cc.ivera.alop.agreement.application.assembler.AgreementAssembler;
import cc.ivera.alop.agreement.application.query.AgreementQueries;
import cc.ivera.alop.agreement.application.query.AgreementQueryHandler;
import cc.ivera.alop.agreement.domain.model.AgreementClosureFacts;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Service-to-service internal endpoints (verified upstream, tenant in trusted header). */
@RestController
@RequestMapping("/internal/agreement/v1/agreements")
public class AgreementInternalController {

  private final AgreementQueryHandler queryHandler;

  public AgreementInternalController(AgreementQueryHandler queryHandler) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
  }

  public record ClosureFactsRequest(
      boolean handoverCompleted, boolean occupancyEnded, boolean receivableSettled,
      boolean depositSettled, boolean refundCompleted, boolean invoiceCompleted,
      boolean reconciliationCompleted, boolean sagaCompleted) {}

  public record ItemsResponse<T>(List<T> items) {}

  @GetMapping("/{agreementId}")
  public ResponseEntity<ApiEnvelope<AgreementView>> getAgreement(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.getAgreement(
        new AgreementQueries.GetAgreementQuery(tenantId, agreementId)));
  }

  @GetMapping("/{agreementId}/parties")
  public ResponseEntity<ApiEnvelope<ItemsResponse<AgreementPartyDto>>> listParties(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(queryHandler.listParties(
        new AgreementQueries.ListAgreementPartiesQuery(tenantId, agreementId, false))));
  }

  @PostMapping("/{agreementId}/closure-readiness")
  public ResponseEntity<ApiEnvelope<AgreementClosureReadinessDto>> closureReadiness(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("agreementId") long agreementId,
      @RequestBody ClosureFactsRequest req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      AgreementView agreement = queryHandler.getAgreement(
          new AgreementQueries.GetAgreementQuery(tenantId, agreementId));
      AgreementClosureFacts facts = new AgreementClosureFacts(
          req.handoverCompleted(), req.occupancyEnded(), req.receivableSettled(),
          req.depositSettled(), req.refundCompleted(), req.invoiceCompleted(),
          req.reconciliationCompleted(), req.sagaCompleted());
      boolean statusClosable = agreement.status() == cc.ivera.alop.agreement.api.enums.AgreementStatus.EXPIRED
          || agreement.status() == cc.ivera.alop.agreement.api.enums.AgreementStatus.TERMINATED;
      List<String> blockers = new java.util.ArrayList<>(facts.blockers());
      if (!statusClosable) blockers.add("AGREEMENT_STATUS:" + agreement.status());
      return new AgreementClosureReadinessDto(agreementId, blockers.isEmpty(), List.copyOf(blockers));
    });
  }

  @FunctionalInterface
  private interface Action<T> {
    T run();
  }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, Action<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "Agreement dependency unavailable", tid));
    }
  }
}
