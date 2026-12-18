package com.company.alop.tax.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.tax.application.service.TaxRuleService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "TAX")
@RequestMapping("/api/admin/v1/tax/rules")
public class TaxV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final TaxRuleService service;

  public TaxV1Controller(TaxRuleService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  @RequirePermission("tax:rule:view")
  @GetMapping("/effective-rate")
  public ResponseEntity<Map<String, Object>> effectiveRate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam("jurisdictionCode") String jurisdictionCode,
      @RequestParam("taxCategoryCode") String taxCategoryCode,
      @RequestParam(value = "asOf", required = false) Instant asOf,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Optional<BigDecimal> rate = service.resolveEffectiveRate(
          actor.tenantId(), jurisdictionCode, taxCategoryCode, asOf != null ? asOf : Instant.now());
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
      body.put("data", Map.of("taxRate", rate.orElse(BigDecimal.ZERO)));
      return ResponseEntity.ok(body);
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "TAX_UNAVAILABLE", "message", "Tax dependency unavailable", "traceId", tid));
    }
  }
}
