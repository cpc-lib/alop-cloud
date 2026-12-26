package cc.ivera.alop.tax.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.tax.application.service.SaleTaxBundleService;
import cc.ivera.alop.tax.application.service.TaxRuleService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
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
  private final SaleTaxBundleService saleTaxBundleService;

  public TaxInternalController(TaxRuleService service) {
    this(service, null);
  }

  @Autowired
  public TaxInternalController(TaxRuleService service, SaleTaxBundleService saleTaxBundleService) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.saleTaxBundleService = saleTaxBundleService;
  }

  public record CalculateTaxReq(
      String jurisdictionCode,
      String taxCategoryCode,
      Instant businessTime,
      BigDecimal amount,
      String currency,
      String amountMode) {}

  @PostMapping("/calculate-sale-bundle")
  public ResponseEntity<ApiEnvelope<SaleTaxBundleService.SaleTaxBundleResult>> calculateSaleBundle(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestBody SaleTaxBundleService.SaleTaxBundleRequest req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    if (tenantId <= 0) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_TENANT_ID", "X-Tenant-Id must be positive", tid));
    }
    if (saleTaxBundleService == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("TAX_UNAVAILABLE", "Sale tax bundle engine not configured", tid));
    }
    try {
      SaleTaxBundleService.SaleTaxBundleResult result = saleTaxBundleService.calculateSaleBundle(tenantId, req);
      return ResponseEntity.ok(ApiEnvelope.ok(result, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("TAX_UNAVAILABLE", "Tax dependency unavailable", tid));
    }
  }

  @PostMapping("/calculate")
  public ResponseEntity<ApiEnvelope<TaxRuleService.TaxCalculationResult>> calculate(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestBody CalculateTaxReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    if (tenantId <= 0) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_TENANT_ID", "X-Tenant-Id must be positive", tid));
    }
    try {
      TaxRuleService.TaxCalculationResult result = service.calculateTax(
          tenantId, req.jurisdictionCode(), req.taxCategoryCode(),
          req.businessTime(), req.amount(), req.currency(), req.amountMode());
      return ResponseEntity.ok(ApiEnvelope.ok(result, tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("TAX_UNAVAILABLE", "Tax dependency unavailable", tid));
    }
  }
}
