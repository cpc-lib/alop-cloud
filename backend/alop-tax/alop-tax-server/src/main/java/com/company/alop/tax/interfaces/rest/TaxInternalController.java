package com.company.alop.tax.interfaces.rest;

import com.company.alop.tax.application.service.TaxRuleService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Internal tax calculation endpoint for downstream billing and settlement services. */
@RestController
@RequestMapping("/internal/v1/tax")
public class TaxInternalController {

  private final TaxRuleService service;

  public TaxInternalController(TaxRuleService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CalculateTaxReq(
      String jurisdictionCode,
      String taxCategoryCode,
      Instant businessTime,
      BigDecimal amount,
      String currency,
      String amountMode) {}

  @PostMapping("/calculate")
  public ResponseEntity<Map<String, Object>> calculate(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestBody CalculateTaxReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    if (tenantId <= 0) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_TENANT_ID", "message", "X-Tenant-Id must be positive", "traceId", tid));
    }
    try {
      TaxRuleService.TaxCalculationResult result = service.calculateTax(
          tenantId, req.jurisdictionCode(), req.taxCategoryCode(),
          req.businessTime(), req.amount(), req.currency(), req.amountMode());
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      body.put("data", result);
      return ResponseEntity.ok(body);
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "TAX_UNAVAILABLE", "message", "Tax dependency unavailable", "traceId", tid));
    }
  }
}
