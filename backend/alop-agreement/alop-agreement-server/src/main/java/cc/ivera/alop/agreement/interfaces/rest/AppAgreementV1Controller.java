package cc.ivera.alop.agreement.interfaces.rest;

import cc.ivera.alop.agreement.application.service.AgreementLifecycleService;
import cc.ivera.alop.agreement.application.service.AgreementRenewalAndHandoverService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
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

/** Customer-facing app-portal agreement & handover endpoints (/api/app/v1/{agreements,handovers}/**). */
@RestController
@RequestMapping("/api/app/v1")
public class AppAgreementV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final AgreementLifecycleService lifecycleService;
  private final AgreementRenewalAndHandoverService renewalService;

  public AppAgreementV1Controller(AgreementLifecycleService lifecycleService) {
    this(lifecycleService, (AgreementRenewalAndHandoverService) null);
  }

  @Autowired
  public AppAgreementV1Controller(
      AgreementLifecycleService lifecycleService,
      AgreementRenewalAndHandoverService renewalService) {
    this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService must not be null");
    this.renewalService = renewalService;
  }

  public AppAgreementV1Controller(AgreementLifecycleService lifecycleService, DataSource dataSource) {
    this(lifecycleService, (AgreementRenewalAndHandoverService) null);
    Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  public record AppSignReq(Integer version, String requestId) {}
  public record AppRenewalDecisionReq(String decision, String reason) {}
  public record AppBidReq(BigDecimal bidMonthlyRent, Integer proposedTermMonths, String remark) {}
  public record AppConfirmHandoverReq(Long signedFileId, String remark) {}

  public record AppAgreementItem(
      long agreementId, String agreementNo, String agreementType, long customerId,
      Instant startTime, Instant endTime, String currency, BigDecimal totalAmount,
      BigDecimal depositAmount, String status, int version) {}
  public record AppSignResponse(long agreementId, String status) {}
  public record AppHandoverItem(
      long handoverId, String handoverNo, long agreementId, String handoverType,
      String status, Long signedFileId) {}
  public record AppHandoverWithItems(
      long handoverId, String handoverNo, long agreementId, String handoverType,
      String status, Long signedFileId, Instant plannedAt, Instant completedAt,
      BigDecimal totalAmount, List<AgreementRenewalAndHandoverService.HandoverItemView> items) {}
  public record AppHandoverListResponse(List<AppHandoverWithItems> items) {}
  public record AppHandoverItemListResponse(List<AgreementRenewalAndHandoverService.HandoverItemView> items) {}

  @GetMapping("/agreements/me")
  public ResponseEntity<ApiEnvelope<List<AppAgreementItem>>> listMyAgreements(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try {
      List<AppAgreementItem> items = lifecycleService.listCustomerAgreements(tenantId, actor.userId()).stream()
          .map(r -> new AppAgreementItem(
              r.id(),
              r.agreementNo(),
              r.agreementType(),
              r.customerId(),
              toInstant(r.startTime()),
              toInstant(r.endTime()),
              r.currency(),
              r.totalAmount(),
              r.depositAmount(),
              r.status(),
              r.version()))
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(items, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App agreement list unavailable", tid));
    }
  }

  @GetMapping("/agreements/{agreementId}")
  public ResponseEntity<ApiEnvelope<AppAgreementItem>> getMyAgreement(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try {
      AgreementLifecycleService.AgreementRecord rec = lifecycleService.findAgreement(tenantId, agreementId)
          .orElse(null);
      if (rec == null || rec.customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("AGREEMENT_NOT_FOUND", "Agreement not found", tid));
      }
      AppAgreementItem item = new AppAgreementItem(
          rec.id(), rec.agreementNo(), rec.agreementType(), rec.customerId(),
          toInstant(rec.startTime()), toInstant(rec.endTime()), rec.currency(),
          rec.totalAmount(), rec.depositAmount(), rec.status(), rec.version());
      return ResponseEntity.ok(ApiEnvelope.ok(item, tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App agreement query unavailable", tid));
    }
  }

  @PostMapping("/agreements/{agreementId}/sign")
  public ResponseEntity<ApiEnvelope<AppSignResponse>> signMyAgreement(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestBody(required = false) AppSignReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    int version = (req != null && req.version() != null) ? req.version() : 0;
    String reqId = (req != null && req.requestId() != null && !req.requestId().isBlank())
        ? req.requestId() : UUID.randomUUID().toString();
    try {
      AgreementLifecycleService.AgreementRecord rec = lifecycleService.findAgreement(tenantId, agreementId)
          .orElse(null);
      if (rec == null || rec.customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("AGREEMENT_NOT_FOUND", "Agreement not found", tid));
      }
      lifecycleService.sign(tenantId, agreementId, version, reqId);
      return ResponseEntity.ok(ApiEnvelope.ok(new AppSignResponse(agreementId, "SIGNED"), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App agreement sign unavailable", tid));
    }
  }

  @GetMapping("/handovers/{handoverId}")
  public ResponseEntity<ApiEnvelope<AppHandoverItem>> getHandover(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("handoverId") long handoverId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try {
      AgreementLifecycleService.CustomerHandoverSummary h =
          lifecycleService.findCustomerHandover(tenantId, handoverId, actor.userId());
      if (h == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("HANDOVER_NOT_FOUND", "Handover not found", tid));
      }
      AppHandoverItem data = new AppHandoverItem(
          h.id(), h.handoverNo(), h.agreementId(), h.handoverType(), h.status(), h.signedFileId());
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App handover query unavailable", tid));
    }
  }

  @GetMapping("/handovers/{handoverId}/items")
  public ResponseEntity<ApiEnvelope<AppHandoverItemListResponse>> listMyHandoverItems(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("handoverId") long handoverId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      AgreementLifecycleService.CustomerHandoverSummary h =
          lifecycleService.findCustomerHandover(actor.tenantId(), handoverId, actor.userId());
      if (h == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("HANDOVER_NOT_FOUND", "Handover not found", tid));
      }
      if (renewalService == null) {
        return ResponseEntity.ok(ApiEnvelope.ok(new AppHandoverItemListResponse(List.of()), tid));
      }
      return ResponseEntity.ok(ApiEnvelope.ok(
          new AppHandoverItemListResponse(renewalService.listHandoverItems(actor.tenantId(), handoverId)), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App handover items unavailable", tid));
    }
  }

  @PostMapping("/handovers/{handoverId}/confirm")
  public ResponseEntity<ApiEnvelope<AppHandoverWithItems>> confirmMyHandover(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("handoverId") long handoverId,
      @RequestBody(required = false) AppConfirmHandoverReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    if (renewalService == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "Handover service unavailable", tid));
    }
    try {
      AgreementRenewalAndHandoverService.HandoverOrderView updated =
          renewalService.confirmHandoverByCustomer(
              actor.tenantId(),
              handoverId,
              actor.userId(),
              req == null ? null : req.signedFileId(),
              req == null ? null : req.remark());
      List<AgreementRenewalAndHandoverService.HandoverItemView> items =
          renewalService.listHandoverItems(actor.tenantId(), updated.id());
      BigDecimal sum = items.stream()
          .map(i -> i.amount() == null ? BigDecimal.ZERO : i.amount())
          .reduce(BigDecimal.ZERO, BigDecimal::add);
      return ResponseEntity.ok(ApiEnvelope.ok(
          new AppHandoverWithItems(
              updated.id(), updated.handoverNo(), updated.agreementId(), updated.handoverType(),
              updated.status(), updated.signedFileId(), updated.plannedAt(), updated.completedAt(),
              sum, items),
          tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App handover confirm unavailable", tid));
    }
  }

  @GetMapping("/agreements/{agreementId}/handovers")
  public ResponseEntity<ApiEnvelope<AppHandoverListResponse>> listMyAgreementHandovers(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("agreementId") long agreementId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      AgreementLifecycleService.AgreementRecord rec = lifecycleService.findAgreement(actor.tenantId(), agreementId)
          .orElse(null);
      if (rec == null || rec.customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("AGREEMENT_NOT_FOUND", "Agreement not found", tid));
      }
      if (renewalService == null) {
        return ResponseEntity.ok(ApiEnvelope.ok(new AppHandoverListResponse(List.of()), tid));
      }
      List<AppHandoverWithItems> out = renewalService.listHandoversByAgreement(actor.tenantId(), agreementId)
          .stream()
          .map(ho -> {
            List<AgreementRenewalAndHandoverService.HandoverItemView> items =
                renewalService.listHandoverItems(actor.tenantId(), ho.id());
            BigDecimal sum = items.stream()
                .map(i -> i.amount() == null ? BigDecimal.ZERO : i.amount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
            return new AppHandoverWithItems(
                ho.id(), ho.handoverNo(), ho.agreementId(), ho.handoverType(),
                ho.status(), ho.signedFileId(), ho.plannedAt(), ho.completedAt(), sum, items);
          })
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(new AppHandoverListResponse(out), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App agreement handovers unavailable", tid));
    }
  }

  @GetMapping("/agreements/{agreementId}/renewal")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.RenewalOverviewView>>
      getMyRenewalOverview(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      AgreementLifecycleService.AgreementRecord rec = lifecycleService.findAgreement(actor.tenantId(), agreementId)
          .orElse(null);
      if (rec == null || rec.customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("AGREEMENT_NOT_FOUND", "Agreement not found", tid));
      }
      if (renewalService == null) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "Renewal service unavailable", tid));
      }
      return ResponseEntity.ok(ApiEnvelope.ok(
          renewalService.getRenewalOverview(actor.tenantId(), agreementId), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App renewal query unavailable", tid));
    }
  }

  @PostMapping("/agreements/{agreementId}/renewal/decision")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.RenewalPriorityView>>
      submitMyRenewalDecision(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestBody AppRenewalDecisionReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      AgreementLifecycleService.AgreementRecord rec = lifecycleService.findAgreement(actor.tenantId(), agreementId)
          .orElse(null);
      if (rec == null || rec.customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("AGREEMENT_NOT_FOUND", "Agreement not found", tid));
      }
      if (renewalService == null) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "Renewal service unavailable", tid));
      }
      return ResponseEntity.ok(ApiEnvelope.ok(
          renewalService.recordRenewalDecision(
              actor.tenantId(), agreementId, req.decision(), req.reason(), actor.userId()),
          tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App renewal decision unavailable", tid));
    }
  }

  @PostMapping("/agreements/{agreementId}/prelisting/bids")
  public ResponseEntity<ApiEnvelope<AgreementRenewalAndHandoverService.BiddingEntryView>>
      submitMyCompetingBid(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("agreementId") long agreementId,
          @RequestBody AppBidReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      AgreementLifecycleService.AgreementRecord rec = lifecycleService.findAgreement(actor.tenantId(), agreementId)
          .orElse(null);
      if (rec == null || rec.customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("AGREEMENT_NOT_FOUND", "Agreement not found", tid));
      }
      if (renewalService == null) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "Renewal service unavailable", tid));
      }
      return ResponseEntity.ok(ApiEnvelope.ok(
          renewalService.submitBid(
              actor.tenantId(), agreementId, "INCUMBENT", actor.userId(),
              "原租户 #" + actor.userId(), req.bidMonthlyRent(), req.proposedTermMonths(),
              req.remark(), actor.userId()),
          tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App bidding unavailable", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }
}
