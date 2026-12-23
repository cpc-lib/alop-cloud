package com.company.alop.agreement.interfaces.internal;

import com.company.alop.agreement.api.dto.AgreementClosureReadinessDto;
import com.company.alop.agreement.api.dto.AgreementPartyDto;
import com.company.alop.agreement.api.dto.AgreementView;
import com.company.alop.agreement.application.assembler.AgreementAssembler;
import com.company.alop.agreement.application.query.AgreementQueries;
import com.company.alop.agreement.application.query.AgreementQueryHandler;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;
import com.company.alop.framework.common.error.BusinessException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

  @GetMapping("/{agreementId}")
  public ResponseEntity<Map<String, Object>> getAgreement(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.getAgreement(
        new AgreementQueries.GetAgreementQuery(tenantId, agreementId)));
  }

  @GetMapping("/{agreementId}/parties")
  public ResponseEntity<Map<String, Object>> listParties(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      List<AgreementPartyDto> parties = queryHandler.listParties(
          new AgreementQueries.ListAgreementPartiesQuery(tenantId, agreementId, false));
      return Map.of("items", parties);
    });
  }

  @PostMapping("/{agreementId}/closure-readiness")
  public ResponseEntity<Map<String, Object>> closureReadiness(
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
      boolean statusClosable = agreement.status() == com.company.alop.agreement.api.enums.AgreementStatus.EXPIRED
          || agreement.status() == com.company.alop.agreement.api.enums.AgreementStatus.TERMINATED;
      List<String> blockers = new java.util.ArrayList<>(facts.blockers());
      if (!statusClosable) blockers.add("AGREEMENT_STATUS:" + agreement.status());
      return new AgreementClosureReadinessDto(agreementId, blockers.isEmpty(), List.copyOf(blockers));
    });
  }

  @FunctionalInterface
  private interface Action<T> {
    T run();
  }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, Action<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      if (data != null) body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "AGREEMENT_UNAVAILABLE", "message", "Agreement dependency unavailable", "traceId", tid));
    }
  }
}
