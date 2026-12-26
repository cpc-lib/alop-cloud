package cc.ivera.alop.agreement.interfaces.rest;

import cc.ivera.alop.agreement.application.service.AgreementLifecycleService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

  @Autowired
  public AppAgreementV1Controller(AgreementLifecycleService lifecycleService) {
    this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService must not be null");
  }

  public AppAgreementV1Controller(AgreementLifecycleService lifecycleService, DataSource dataSource) {
    this(lifecycleService);
    Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  public record AppSignReq(Integer version, String requestId) {}

  public record AppAgreementItem(
      long agreementId, String agreementNo, String agreementType, long customerId,
      Instant startTime, Instant endTime, String currency, BigDecimal totalAmount,
      BigDecimal depositAmount, String status, int version) {}
  public record AppSignResponse(long agreementId, String status) {}
  public record AppHandoverItem(
      long handoverId, String handoverNo, long agreementId, String handoverType,
      String status, Object signedFileId) {}

  @GetMapping("/agreements/me")
  public ResponseEntity<ApiEnvelope<List<AppAgreementItem>>> listMyAgreements(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try {
      List<Map<String, Object>> rows = lifecycleService.listCustomerAgreements(tenantId, actor.userId());
      List<AppAgreementItem> items = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        items.add(new AppAgreementItem(
            toLong(col(r, "id")),
            toStr(col(r, "agreement_no")),
            toStr(col(r, "agreement_type")),
            toLong(col(r, "customer_id")),
            toInstant(col(r, "start_time")),
            toInstant(col(r, "end_time")),
            toStr(col(r, "currency")),
            toDecimal(col(r, "total_amount")),
            toDecimal(col(r, "deposit_amount")),
            toStr(col(r, "status")),
            toInt(col(r, "version"))));
      }
      return ResponseEntity.ok(ApiEnvelope.ok(items, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App agreement list unavailable", tid));
    }
  }

  @GetMapping("/agreements/{agreementId}")
  public ResponseEntity<ApiEnvelope<AgreementLifecycleService.AgreementRecord>> getMyAgreement(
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
      return ResponseEntity.ok(ApiEnvelope.ok(rec, tid));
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
      Map<String, Object> r = lifecycleService.findCustomerHandover(tenantId, handoverId, actor.userId());
      if (r == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("HANDOVER_NOT_FOUND", "Handover not found", tid));
      }
      AppHandoverItem data = new AppHandoverItem(
          toLong(col(r, "id")),
          toStr(col(r, "handover_no")),
          toLong(col(r, "agreement_id")),
          toStr(col(r, "handover_type")),
          toStr(col(r, "status")),
          col(r, "signed_file_id"));
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AGREEMENT_UNAVAILABLE", "App handover query unavailable", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static int toInt(Object val) {
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static BigDecimal toDecimal(Object val) {
    if (val == null) return null;
    if (val instanceof BigDecimal bd) return bd;
    return new BigDecimal(String.valueOf(val));
  }

  private static Instant toInstant(Object val) {
    if (val == null) return null;
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    return Instant.parse(String.valueOf(val));
  }
}
