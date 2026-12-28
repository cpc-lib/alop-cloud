package cc.ivera.alop.agreement.interfaces.rest;

import cc.ivera.alop.agreement.application.service.AgreementExtensionsService;
import cc.ivera.alop.agreement.application.service.AgreementLifecycleService;
import cc.ivera.alop.agreement.application.service.AgreementRenewalAndHandoverService;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@DataScope(resourceType = "AGREEMENT")
@RequestMapping("/api/admin/v1")
public class AgreementV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final AgreementLifecycleService service;
  private final AgreementExtensionsService extensionsService;
  private final AgreementRenewalAndHandoverService renewalAndHandoverService;

  public AgreementV1Controller(
      AgreementLifecycleService service, AgreementExtensionsService extensionsService) {
    this(service, extensionsService, null);
  }

  @Autowired
  public AgreementV1Controller(
      AgreementLifecycleService service,
      AgreementExtensionsService extensionsService,
      AgreementRenewalAndHandoverService renewalAndHandoverService) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.extensionsService = Objects.requireNonNull(extensionsService, "extensionsService must not be null");
    this.renewalAndHandoverService = renewalAndHandoverService;
  }

  public record CreateAgreementReq(
      String agreementNo, String agreementType, long customerId, long quotationVersionId,
      long reservationId, Instant startTime, Instant endTime, String currency,
      BigDecimal totalAmount, BigDecimal depositAmount) {}
  public record SignAgreementReq(int version, String requestId) {}
  public record AddPartyReq(
      String partyRole, String partyType, Long customerId, Long organizationId,
      String legalNameSnapshot, String taxNoSnapshot, String contactNameSnapshot,
      String emailSnapshot, Instant effectiveFrom) {}
  public record ReasonVersionReq(String reason, int version) {}
  public record CreateTransferReq(
      long agreementId, long fromResourceUnitId, long toResourceUnitId,
      Instant requestedEffectiveAt, String reasonType, String reason) {}
  public record ParkingVehicleBindingReq(
      long agreementItemId, long parkingResourceId, long vehicleId,
      Instant effectiveFrom, Instant effectiveTo) {}

  public record AgreementStatusResponse(long agreementId, String status) {}
  public record ItemsResponse<T>(List<T> items) {}

  public record AddHandoverItemReq(
      String itemType, String itemName, String beforeValue, String afterValue,
      BigDecimal unitPrice, BigDecimal amount, Long evidenceFileId) {}

  public record OpenRenewalReq(String priorityMode, Integer windowDays) {}
  public record RenewalDecisionReq(String decision, String reason) {}
  public record PublishPrelistingReq(BigDecimal askingMonthlyRent, String remark) {}
  public record SubmitBidReq(
      String bidderType, Long bidderCustomerId, String bidderName,
      BigDecimal bidMonthlyRent, Integer proposedTermMonths, String remark) {}
  public record AwardBidReq(int prelistingVersion) {}
  public record CancelPrelistingReq(int prelistingVersion, String reason) {}

  @RequirePermission("agreement:create")
  @GetMapping("/agreements")
  public ResponseEntity<ApiEnvelope<ItemsResponse<AgreementLifecycleService.CustomerAgreementSummary>>> list(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(service.listAgreements(actor.tenantId(), status, limit)));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/agreements")
  public ResponseEntity<ApiEnvelope<Object>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateAgreementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDraft(
        actor.tenantId(), req.agreementNo(), req.agreementType(), req.customerId(),
        req.quotationVersionId(), req.reservationId(), req.startTime(), req.endTime(),
        req.currency(), req.totalAmount(), req.depositAmount()));
  }

  @RequirePermission("agreement:approve")
  @PostMapping("/agreements/{agreementId}/submit")
  public ResponseEntity<ApiEnvelope<AgreementStatusResponse>> submit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.submit(actor.tenantId(), agreementId, version);
      return new AgreementStatusResponse(agreementId, "SUBMITTED");
    });
  }

  @RequirePermission("agreement:sign")
  @PostMapping("/agreements/{agreementId}/sign")
  public ResponseEntity<ApiEnvelope<AgreementStatusResponse>> sign(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody SignAgreementReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.sign(actor.tenantId(), agreementId, req.version(),
          req.requestId() != null ? req.requestId() : UUID.randomUUID().toString());
      return new AgreementStatusResponse(agreementId, "SIGNED");
    });
  }

  @RequirePermission("agreement:terminate")
  @PostMapping("/agreements/{agreementId}/terminate")
  public ResponseEntity<ApiEnvelope<AgreementStatusResponse>> terminate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.requestTermination(actor.tenantId(), agreementId, version);
      return new AgreementStatusResponse(agreementId, "TERMINATING");
    });
  }

  @RequirePermission("agreement:terminate")
  @PostMapping("/agreements/{agreementId}/close")
  public ResponseEntity<ApiEnvelope<AgreementStatusResponse>> close(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestParam(value = "reason", defaultValue = "NORMAL_EXPIRY") String reason,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.close(actor.tenantId(), agreementId, version, reason);
      return new AgreementStatusResponse(agreementId, "CLOSED");
    });
  }

  @RequirePermission("agreement:party:view")
  @GetMapping("/agreements/{agreementId}/parties")
  public ResponseEntity<ApiEnvelope<ItemsResponse<?>>> listParties(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(extensionsService.listParties(actor.tenantId(), agreementId)));
  }

  @RequirePermission("agreement:party:manage")
  @PostMapping("/agreements/{agreementId}/parties")
  public ResponseEntity<ApiEnvelope<Object>> addParty(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody AddPartyReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> extensionsService.addParty(
        actor.tenantId(), agreementId, req.partyRole(), req.partyType(), req.customerId(),
        req.organizationId(), req.legalNameSnapshot(), req.taxNoSnapshot(),
        req.contactNameSnapshot(), req.emailSnapshot(), req.effectiveFrom(), actor.userId()));
  }

  @RequirePermission("agreement:party:view")
  @GetMapping("/agreements/{agreementId}/party-changes")
  public ResponseEntity<ApiEnvelope<ItemsResponse<?>>> listPartyChanges(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(extensionsService.listPartyChanges(actor.tenantId(), agreementId)));
  }

  @RequirePermission("agreement:party:change")
  @DeleteMapping("/agreements/{agreementId}/parties/{partyId}")
  public ResponseEntity<ApiEnvelope<Object>> removeParty(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @PathVariable("partyId") long partyId,
      @RequestBody(required = false) ReasonVersionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    int version = req != null ? req.version() : 0;
    return execute(traceId, () -> extensionsService.removeParty(
        actor.tenantId(), agreementId, partyId, version, actor.userId()));
  }

  @RequirePermission("agreement:resource-transfer:create")
  @GetMapping("/resource-transfers")
  public ResponseEntity<ApiEnvelope<ItemsResponse<?>>> listTransfers(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "agreementId", required = false) Long agreementId,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        extensionsService.listResourceTransfers(actor.tenantId(), agreementId, status)));
  }

  @RequirePermission("agreement:resource-transfer:create")
  @PostMapping("/resource-transfers")
  public ResponseEntity<ApiEnvelope<Object>> createTransfer(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateTransferReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> extensionsService.createResourceTransfer(
        actor.tenantId(), req.agreementId(), req.fromResourceUnitId(), req.toResourceUnitId(),
        req.requestedEffectiveAt(), req.reasonType(), req.reason(), actor.userId()));
  }

  @RequirePermission("agreement:resource-transfer:approve")
  @PostMapping("/resource-transfers/{transferId}/submit")
  public ResponseEntity<ApiEnvelope<Object>> submitTransfer(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("transferId") long transferId,
      @RequestBody(required = false) ReasonVersionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String reason = req != null ? req.reason() : null;
    int version = req != null ? req.version() : 0;
    return execute(traceId, () -> extensionsService.submitResourceTransfer(
        actor.tenantId(), transferId, reason, version, actor.userId()));
  }

  @RequirePermission("parking:vehicle:bind")
  @PostMapping("/agreements/{agreementId}/parking-vehicle-bindings")
  public ResponseEntity<ApiEnvelope<Object>> bindParkingVehicle(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody ParkingVehicleBindingReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> extensionsService.bindParkingVehicle(
        actor.tenantId(), agreementId, req.agreementItemId(), req.parkingResourceId(),
        req.vehicleId(), req.effectiveFrom(), req.effectiveTo(), actor.userId()));
  }

  @RequirePermission("agreement:create")
  @GetMapping("/agreements/{agreementId}/handovers")
  public ResponseEntity<ApiEnvelope<ItemsResponse<AgreementRenewalAndHandoverService.HandoverOrderView>>>
      listHandovers(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        requireRenewalSvc().listHandoversByAgreement(actor.tenantId(), agreementId)));
  }

  @RequirePermission("agreement:terminate")
  @PostMapping("/agreements/{agreementId}/handovers/move-out")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.HandoverOrderView>>
      ensureMoveOutHandover(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () ->
        requireRenewalSvc().createMoveOutHandoverIfMissing(actor.tenantId(), agreementId));
  }

  @RequirePermission("agreement:create")
  @GetMapping({"/agreements/handovers/{handoverOrderId}/items", "/handovers/{handoverOrderId}/items"})
  public ResponseEntity<ApiEnvelope<ItemsResponse<AgreementRenewalAndHandoverService.HandoverItemView>>>
      listHandoverItems(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("handoverOrderId") long handoverOrderId,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        requireRenewalSvc().listHandoverItems(actor.tenantId(), handoverOrderId)));
  }

  @RequirePermission("agreement:terminate")
  @PostMapping({"/agreements/handovers/{handoverOrderId}/items", "/handovers/{handoverOrderId}/items"})
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.HandoverItemView>>
      addHandoverItem(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("handoverOrderId") long handoverOrderId,
          @RequestBody AddHandoverItemReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> requireRenewalSvc().addHandoverItem(
        actor.tenantId(), handoverOrderId, req.itemType(), req.itemName(),
        req.beforeValue(), req.afterValue(), req.unitPrice(), req.amount(), req.evidenceFileId()));
  }

  @RequirePermission("agreement:create")
  @GetMapping("/agreements/{agreementId}/renewal")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.RenewalOverviewView>>
      getRenewalOverview(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> requireRenewalSvc().getRenewalOverview(actor.tenantId(), agreementId));
  }

  @RequirePermission("agreement:approve")
  @PostMapping("/agreements/{agreementId}/renewal/open")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.RenewalPriorityView>>
      openRenewalWindow(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestBody(required = false) OpenRenewalReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    OpenRenewalReq safe = req != null ? req : new OpenRenewalReq("MATCH_OFFER", 90);
    return execute(traceId, () -> requireRenewalSvc().openRenewalWindow(
        actor.tenantId(), agreementId, safe.priorityMode(), safe.windowDays()));
  }

  @RequirePermission("agreement:approve")
  @PostMapping("/agreements/{agreementId}/renewal/decision")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.RenewalPriorityView>>
      recordRenewalDecision(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestBody RenewalDecisionReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> requireRenewalSvc().recordRenewalDecision(
        actor.tenantId(), agreementId, req.decision(), req.reason(), actor.userId()));
  }

  @RequirePermission("agreement:approve")
  @PostMapping("/agreements/{agreementId}/prelisting")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.PrelistingView>>
      publishPrelisting(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestBody PublishPrelistingReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> requireRenewalSvc().publishPreListing(
        actor.tenantId(), agreementId, req.askingMonthlyRent(), req.remark(), actor.userId()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/agreements/{agreementId}/prelisting/bids")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.BiddingEntryView>>
      submitPrelistingBid(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestBody SubmitBidReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> requireRenewalSvc().submitBid(
        actor.tenantId(), agreementId, req.bidderType(), req.bidderCustomerId(),
        req.bidderName(), req.bidMonthlyRent(), req.proposedTermMonths(),
        req.remark(), actor.userId()));
  }

  @RequirePermission("agreement:approve")
  @PostMapping("/agreements/{agreementId}/prelisting/bids/{bidId}/award")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.PrelistingView>>
      awardPrelistingBid(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @PathVariable("bidId") long bidId,
          @RequestBody AwardBidReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> requireRenewalSvc().awardBid(
        actor.tenantId(), agreementId, bidId, req.prelistingVersion(), actor.userId()));
  }

  @RequirePermission("agreement:approve")
  @PostMapping("/agreements/{agreementId}/prelisting/cancel")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.PrelistingView>>
      cancelPrelisting(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestBody CancelPrelistingReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> requireRenewalSvc().cancelPrelisting(
        actor.tenantId(), agreementId, req.prelistingVersion(), req.reason(), actor.userId()));
  }

  @RequirePermission("agreement:create")
  @PostMapping("/agreements/{agreementId}/prelisting/create-draft")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.AwardedDraftResult>>
      createDraftFromAwardedPrelisting(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> requireRenewalSvc().createDraftFromAwardedPrelisting(
        actor.tenantId(), agreementId, actor.userId()));
  }

  private AgreementRenewalAndHandoverService requireRenewalSvc() {
    if (renewalAndHandoverService == null) {
      throw new IllegalStateException("AgreementRenewalAndHandoverService is not configured");
    }
    return renewalAndHandoverService;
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
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "Agreement dependency unavailable", tid));
    }
  }
}
