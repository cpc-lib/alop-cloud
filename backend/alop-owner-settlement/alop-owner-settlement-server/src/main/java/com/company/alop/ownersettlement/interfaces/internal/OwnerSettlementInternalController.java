package com.company.alop.ownersettlement.interfaces.internal;

import com.company.alop.ownersettlement.api.dto.OwnerStatementDto;
import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import com.company.alop.ownersettlement.application.assembler.OwnerSettlementAssembler;
import com.company.alop.ownersettlement.application.command.ConfirmApPayableCommand;
import com.company.alop.ownersettlement.application.saga.StatementPayableSagaCoordinator;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.statement.OwnerStatement;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Internal endpoint allowing AP to confirm {@code OwnerPayable} creation/payout status back
 * to Owner Settlement (INV-OS-3, INV-OS-7).
 */
@RequestMapping("/internal/owner-settlement/v1")
public class OwnerSettlementInternalController {

  public record PayableConfirmRequest(
      long apPayableId,
      String payableStatus,
      String idempotencyKey) {}

  private final StatementPayableSagaCoordinator sagaCoordinator;
  private final OwnerSettlementAssembler assembler;

  public OwnerSettlementInternalController(
      StatementPayableSagaCoordinator sagaCoordinator,
      OwnerSettlementAssembler assembler) {
    this.sagaCoordinator = Objects.requireNonNull(sagaCoordinator);
    this.assembler = Objects.requireNonNull(assembler);
  }

  @PostMapping("/statements/{statementId}/payable-confirmation")
  public ResponseEntity<Map<String, Object>> confirmPayable(
      @RequestParam("tenantId") long tenantId,
      @PathVariable("statementId") long statementId,
      @RequestBody PayableConfirmRequest request) {
    try {
      OwnerPayableStatus status = request.payableStatus() == null || request.payableStatus().isBlank()
          ? OwnerPayableStatus.CREATED
          : OwnerPayableStatus.valueOf(request.payableStatus().trim().toUpperCase());
      OwnerStatement updated = sagaCoordinator.confirmPayable(new ConfirmApPayableCommand(
          tenantId, statementId, request.apPayableId(), status, request.idempotencyKey()));
      OwnerStatementDto dto = assembler.toDto(updated);
      return ResponseEntity.ok(Map.of("code", "0", "data", dto));
    } catch (OwnerSettlementDomainException ex) {
      return ResponseEntity.status(HttpStatus.CONFLICT)
          .body(Map.of("code", ex.errorCode(), "message", ex.getMessage()));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage()));
    }
  }
}
