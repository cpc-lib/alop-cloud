package cc.ivera.alop.crm.interfaces.rest;

import cc.ivera.alop.crm.application.service.CrmCustomerService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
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
import org.springframework.web.bind.annotation.RequestParam;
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
  public record AdvanceStageReq(int version, String targetStage, String reason, String lostReasonCode) {}
  public record CompleteViewingReq(String customerFeedback, String intentionLevel, String advisorComment) {}
  public record CreateQuotationReq(
      String quotationNo, long customerId, long opportunityId, Instant validUntil,
      String currency, BigDecimal discountAmount, BigDecimal depositAmount,
      Integer billingCycleMonths, List<CrmCustomerService.QuotationItemCmd> items) {}

  public record LeadIdResponse(long leadId) {}
  public record ConvertLeadResponse(long leadId, CrmCustomerService.CustomerRecord customer) {}
  public record TransferOwnerResponse(long customerId, long newOwnerId) {}

  @RequirePermission("crm:lead:manage")
  @GetMapping("/leads")
  public ResponseEntity<ApiEnvelope<List<CrmCustomerService.LeadRecord>>> listLeads(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listLeads(actor.tenantId(), status, limit));
  }

  @RequirePermission("crm:lead:manage")
  @PostMapping("/leads")
  public ResponseEntity<ApiEnvelope<LeadIdResponse>> createLead(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateLeadReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new LeadIdResponse(
        service.createLead(actor.tenantId(), req.leadNo(), req.source(), req.name(), req.ownerUserId())));
  }

  @RequirePermission("crm:lead:manage")
  @PostMapping("/leads/{leadId}/convert")
  public ResponseEntity<ApiEnvelope<ConvertLeadResponse>> convertLead(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("leadId") long leadId,
      @RequestBody CreateCustomerReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ConvertLeadResponse(leadId,
        service.convertLead(
            actor.tenantId(), leadId, req.customerNo(), req.customerType(), req.customerName(), req.ownerUserId())));
  }

  @RequirePermission("crm:customer:edit")
  @PostMapping("/customers")
  public ResponseEntity<ApiEnvelope<CrmCustomerService.CustomerRecord>> createCustomer(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateCustomerReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createCustomer(
        actor.tenantId(), req.customerNo(), req.customerType(), req.customerName(), req.ownerUserId()));
  }

  @RequirePermission("crm:customer:view")
  @GetMapping("/customers/{customerId}")
  public ResponseEntity<ApiEnvelope<CrmCustomerService.CustomerRecord>> getCustomer(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("customerId") long customerId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.findCustomer(actor.tenantId(), customerId)
        .orElseThrow(() -> new BusinessException(cc.ivera.alop.framework.common.error.CommonErrors.TENANT_ACCESS_DENIED)));
  }

  @RequirePermission("crm:customer:edit")
  @PostMapping("/customers/{customerId}/transfer-owner")
  public ResponseEntity<ApiEnvelope<TransferOwnerResponse>> transferOwner(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("customerId") long customerId,
      @RequestBody TransferOwnerReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.transferCustomerOwnership(actor.tenantId(), customerId, req.version(), req.newOwnerId(), req.reason(), actor.userId());
      return new TransferOwnerResponse(customerId, req.newOwnerId());
    });
  }

  @RequirePermission("crm:customer:view")
  @GetMapping("/opportunities")
  public ResponseEntity<ApiEnvelope<List<CrmCustomerService.OpportunityRecord>>> listOpportunities(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "customerId", required = false) Long customerId,
      @RequestParam(value = "stage", required = false) String stage,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listOpportunities(actor.tenantId(), customerId, stage, limit));
  }

  @RequirePermission("crm:customer:edit")
  @PostMapping("/opportunities")
  public ResponseEntity<ApiEnvelope<CrmCustomerService.OpportunityRecord>> createOpportunity(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateOpportunityReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createOpportunity(
        actor.tenantId(), req.opportunityNo(), req.customerId(), req.opportunityType(),
        req.expectedStart(), req.expectedEnd(), req.ownerUserId()));
  }

  @RequirePermission("crm:customer:edit")
  @PostMapping("/opportunities/{opportunityId}/stage")
  public ResponseEntity<ApiEnvelope<CrmCustomerService.OpportunityRecord>> advanceOpportunityStage(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("opportunityId") long opportunityId,
      @RequestBody AdvanceStageReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.advanceOpportunityStage(
        actor.tenantId(), opportunityId, req.version(), req.targetStage(),
        req.reason(), req.lostReasonCode(), actor.userId()));
  }

  @RequirePermission("crm:customer:edit")
  @PostMapping("/viewings/{viewingId}/complete")
  public ResponseEntity<ApiEnvelope<CrmCustomerService.ViewingRecord>> completeViewing(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("viewingId") long viewingId,
      @RequestBody(required = false) CompleteViewingReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.completeViewing(
        actor.tenantId(), viewingId,
        req != null ? req.customerFeedback() : null,
        req != null ? req.intentionLevel() : null,
        req != null ? req.advisorComment() : null));
  }

  @RequirePermission("crm:quotation:create")
  @PostMapping("/quotations")
  public ResponseEntity<ApiEnvelope<CrmCustomerService.QuotationResult>> createQuotation(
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
  public ResponseEntity<ApiEnvelope<CrmCustomerService.QuotationVersionState>> sendQuotation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("quotationId") long quotationId,
      @PathVariable("versionNo") int versionNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.sendQuotationVersion(actor.tenantId(), quotationId, versionNo));
  }

  @RequirePermission("crm:quotation:approve")
  @PostMapping("/quotations/{quotationId}/versions/{versionNo}/accept")
  public ResponseEntity<ApiEnvelope<CrmCustomerService.QuotationVersionState>> acceptQuotation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("quotationId") long quotationId,
      @PathVariable("versionNo") int versionNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.acceptQuotationVersion(actor.tenantId(), quotationId, versionNo));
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
          .body(ApiEnvelope.error("CRM_UNAVAILABLE", "CRM dependency unavailable", tid));
    }
  }
}
