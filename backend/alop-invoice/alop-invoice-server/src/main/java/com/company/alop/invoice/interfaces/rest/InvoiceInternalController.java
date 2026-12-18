package com.company.alop.invoice.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.invoice.application.service.InvoiceService;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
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
  public ResponseEntity<Map<String, Object>> getInstruction(
      @RequestHeader(value = "X-Tenant-Id", defaultValue = "0") long tenantId,
      @PathVariable("instructionId") long instructionId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      InvoiceService.DeliveryInstructionDetail detail = service.getDeliveryInstruction(tenantId, instructionId);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      body.put("data", detail);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INVOICE_UNAVAILABLE", "message", "Invoice dependency unavailable", "traceId", tid));
    }
  }
}
