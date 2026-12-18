package com.company.alop.crm.interfaces.rest;

import com.company.alop.crm.application.service.CrmCustomerService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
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
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "CUSTOMER")
@RequestMapping("/api/admin/v1")
public class CrmV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final CrmCustomerService service;

  public CrmV1Controller(CrmCustomerService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateLeadReq(String leadNo, String source, String name, Long ownerUserId) {}
  public record CreateCustomerReq(String customerNo, String customerType, String customerName, Long ownerUserId) {}
  public record TransferOwnerReq(int version, long newOwnerId, String reason) {}
  public record CreateOpportunityReq(
      String opportunityNo, long customerId, String opportunityType,
      Instant expectedStart, Instant expectedEnd, Long ownerUserId) {}
  public record CreateQuotationReq(
      String quotationNo, long customerId, long opportunityId, Instant validUntil,
      String currency, BigDecimal discountAmount, BigDecimal depositAmount,
      Integer billingCycleMonths, List<CrmCustomerService.QuotationItemCmd> items) {}

  @RequirePermission("crm:lead:manage")
  @PostMapping("/leads")
  public ResponseEntity<Map<String, Object>> createLead(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateLeadReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("leadId",
        service.createLead(actor.tenantId(), req.leadNo(), req.source(), req.name(), req.ownerUserId())));
  }

  @RequirePermission("crm:lead:manage")
  @PostMapping("/leads/{leadId}/convert")
  public ResponseEntity<Map<String, Object>> convertLead(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("leadId") long leadId,
      @RequestBody CreateCustomerReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("leadId", leadId, "customer",
        service.createCustomer(actor.tenantId(), req.customerNo(), req.customerType(), req.customerName(), req.ownerUserId())));
  }

  @RequirePermission("crm:customer:edit")
  @PostMapping("/customers")
  public ResponseEntity<Map<String, Object>> createCustomer(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateCustomerReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createCustomer(
        actor.tenantId(), req.customerNo(), req.customerType(), req.customerName(), req.ownerUserId()));
  }

  @RequirePermission("crm:customer:view")
  @GetMapping("/customers/{customerId}")
  public ResponseEntity<Map<String, Object>> getCustomer(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("customerId") long customerId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.findCustomer(actor.tenantId(), customerId)
        .orElseThrow(() -> new BusinessException(com.company.alop.framework.common.error.CommonErrors.TENANT_ACCESS_DENIED)));
  }

  @RequirePermission("crm:customer:edit")
  @PostMapping("/customers/{customerId}/transfer-owner")
  public ResponseEntity<Map<String, Object>> transferOwner(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("customerId") long customerId,
      @RequestBody TransferOwnerReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.transferCustomerOwnership(actor.tenantId(), customerId, req.version(), req.newOwnerId(), req.reason(), actor.userId());
      return Map.of("customerId", customerId, "newOwnerId", req.newOwnerId());
    });
  }

  @RequirePermission("crm:customer:edit")
  @PostMapping("/opportunities")
  public ResponseEntity<Map<String, Object>> createOpportunity(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateOpportunityReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createOpportunity(
        actor.tenantId(), req.opportunityNo(), req.customerId(), req.opportunityType(),
        req.expectedStart(), req.expectedEnd(), req.ownerUserId()));
  }

  @RequirePermission("crm:quotation:create")
  @PostMapping("/quotations")
  public ResponseEntity<Map<String, Object>> createQuotation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateQuotationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createQuotation(
        actor.tenantId(), req.quotationNo(), req.customerId(), req.opportunityId(),
        req.validUntil(), req.currency(), req.discountAmount(), req.depositAmount(),
        req.billingCycleMonths(), actor.userId(), req.items()));
  }

  @RequirePermission("crm:quotation:create")
  @PostMapping("/quotations/{quotationId}/versions/{versionNo}/send")
  public ResponseEntity<Map<String, Object>> sendQuotation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("quotationId") long quotationId,
      @PathVariable("versionNo") int versionNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.sendQuotationVersion(actor.tenantId(), quotationId, versionNo));
  }

  @RequirePermission("crm:quotation:approve")
  @PostMapping("/quotations/{quotationId}/versions/{versionNo}/accept")
  public ResponseEntity<Map<String, Object>> acceptQuotation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("quotationId") long quotationId,
      @PathVariable("versionNo") int versionNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.acceptQuotationVersion(actor.tenantId(), quotationId, versionNo));
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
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
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "CRM_UNAVAILABLE", "message", "CRM dependency unavailable", "traceId", tid));
    }
  }
}
