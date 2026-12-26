package cc.ivera.alop.tax.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.tax.application.service.TaxRuleService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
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

  public record CreateTaxRuleReq(
      String jurisdictionCode, String taxCategoryCode, String taxMode,
      BigDecimal taxRate, Instant effectiveFrom, Instant effectiveTo) {}

  public record VersionReasonReq(Integer version, String reason) {}

  public record TaxRuleListResponse(List<TaxRuleService.TaxRuleRecord> items) {}
  public record EffectiveRateResponse(BigDecimal taxRate) {}

  @RequirePermission("tax:rule:view")
  @GetMapping
  public ResponseEntity<ApiEnvelope<TaxRuleListResponse>> list(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "category", required = false) String category,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new TaxRuleListResponse(service.listRules(actor.tenantId(), category, status)));
  }

  @RequirePermission("tax:rule:manage")
  @PostMapping
  public ResponseEntity<ApiEnvelope<TaxRuleService.TaxRuleRecord>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateTaxRuleReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDraftRule(
        actor.tenantId(), req.jurisdictionCode(), req.taxCategoryCode(),
        req.taxMode(), req.taxRate(), req.effectiveFrom(), req.effectiveTo()));
  }

  @RequirePermission("tax:rule:publish")
  @PostMapping("/{id}/publish")
  public ResponseEntity<ApiEnvelope<TaxRuleService.TaxRuleRecord>> publish(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestBody(required = false) VersionReasonReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    Integer version = req != null ? req.version() : null;
    return execute(traceId, () -> service.publishDraftRule(actor.tenantId(), id, version));
  }

  @RequirePermission("tax:rule:view")
  @GetMapping("/effective-rate")
  public ResponseEntity<ApiEnvelope<EffectiveRateResponse>> effectiveRate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam("jurisdictionCode") String jurisdictionCode,
      @RequestParam("taxCategoryCode") String taxCategoryCode,
      @RequestParam(value = "asOf", required = false) Instant asOf,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      Optional<BigDecimal> rate = service.resolveEffectiveRate(
          actor.tenantId(), jurisdictionCode, taxCategoryCode, asOf != null ? asOf : Instant.now());
      return new EffectiveRateResponse(rate.orElse(BigDecimal.ZERO));
    });
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, SqlAction<T> action) {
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
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("TAX_UNAVAILABLE", "Tax dependency unavailable", tid));
    }
  }
}
