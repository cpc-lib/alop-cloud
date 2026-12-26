package cc.ivera.alop.invoice.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Internal invoice delivery instruction lookup endpoint for Notification Service. */
@RestController
@RequestMapping("/internal/v1/invoice-delivery-instructions")
public class InvoiceInternalController {

  private final InvoiceService service;

  public InvoiceInternalController(InvoiceService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  @GetMapping("/{instructionId}")
  public ResponseEntity<ApiEnvelope<InvoiceService.DeliveryInstructionDetail>> getInstruction(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("instructionId") long instructionId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    if (tenantId <= 0) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_TENANT_ID", "X-Tenant-Id must be positive", tid));
    }
    try {
      InvoiceService.DeliveryInstructionDetail detail = service.getDeliveryInstruction(tenantId, instructionId);
      return ResponseEntity.ok(ApiEnvelope.ok(detail, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INVOICE_UNAVAILABLE", "Invoice dependency unavailable", tid));
    }
  }
}
