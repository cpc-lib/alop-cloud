package cc.ivera.alop.ownersettlement.interfaces.internal;

import cc.ivera.alop.ownersettlement.api.dto.OwnerStatementDto;
import cc.ivera.alop.ownersettlement.api.enums.OwnerPayableStatus;
import cc.ivera.alop.ownersettlement.application.assembler.OwnerSettlementAssembler;
import cc.ivera.alop.ownersettlement.application.command.ConfirmApPayableCommand;
import cc.ivera.alop.ownersettlement.application.saga.StatementPayableSagaCoordinator;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import cc.ivera.alop.ownersettlement.domain.statement.OwnerStatement;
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

  public record PayableConfirmResponse(String code, String message, OwnerStatementDto data) {
    static PayableConfirmResponse ok(OwnerStatementDto data) {
      return new PayableConfirmResponse("0", null, data);
    }

    static PayableConfirmResponse error(String code, String message) {
      return new PayableConfirmResponse(code, message, null);
    }
  }

  @PostMapping("/statements/{statementId}/payable-confirmation")
  public ResponseEntity<PayableConfirmResponse> confirmPayable(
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
      return ResponseEntity.ok(PayableConfirmResponse.ok(dto));
    } catch (OwnerSettlementDomainException ex) {
      return ResponseEntity.status(HttpStatus.CONFLICT)
          .body(PayableConfirmResponse.error(ex.errorCode(), ex.getMessage()));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(PayableConfirmResponse.error("INVALID_ARGUMENT", ex.getMessage()));
    }
  }
}
