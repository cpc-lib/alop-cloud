package com.company.alop.agreement.interfaces.rest;

import com.company.alop.agreement.application.service.AgreementLifecycleService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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

  @GetMapping("/agreements/me")
  public ResponseEntity<Map<String, Object>> listMyAgreements(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try {
      List<Map<String, Object>> rows = lifecycleService.listCustomerAgreements(tenantId, actor.userId());
      List<Map<String, Object>> items = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("agreementId", toLong(col(r, "id")));
        row.put("agreementNo", toStr(col(r, "agreement_no")));
        row.put("agreementType", toStr(col(r, "agreement_type")));
        row.put("customerId", toLong(col(r, "customer_id")));
        row.put("startTime", toInstant(col(r, "start_time")));
        row.put("endTime", toInstant(col(r, "end_time")));
        row.put("currency", toStr(col(r, "currency")));
        row.put("totalAmount", toDecimal(col(r, "total_amount")));
        row.put("depositAmount", toDecimal(col(r, "deposit_amount")));
        row.put("status", toStr(col(r, "status")));
        row.put("version", toInt(col(r, "version")));
        items.add(row);
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "AGREEMENT_UNAVAILABLE", "message", "App agreement list unavailable", "traceId", tid));
    }
  }

  @GetMapping("/agreements/{agreementId}")
  public ResponseEntity<Map<String, Object>> getMyAgreement(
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
            .body(Map.of("code", "AGREEMENT_NOT_FOUND", "message", "Agreement not found", "traceId", tid));
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", rec));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "AGREEMENT_UNAVAILABLE", "message", "App agreement query unavailable", "traceId", tid));
    }
  }

  @PostMapping("/agreements/{agreementId}/sign")
  public ResponseEntity<Map<String, Object>> signMyAgreement(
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
            .body(Map.of("code", "AGREEMENT_NOT_FOUND", "message", "Agreement not found", "traceId", tid));
      }
      lifecycleService.sign(tenantId, agreementId, version, reqId);
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid,
          "data", Map.of("agreementId", agreementId, "status", "SIGNED")));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "AGREEMENT_UNAVAILABLE", "message", "App agreement sign unavailable", "traceId", tid));
    }
  }

  @GetMapping("/handovers/{handoverId}")
  public ResponseEntity<Map<String, Object>> getHandover(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("handoverId") long handoverId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try {
      Map<String, Object> r = lifecycleService.findCustomerHandover(tenantId, handoverId, actor.userId());
      if (r == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "HANDOVER_NOT_FOUND", "message", "Handover not found", "traceId", tid));
      }
      Map<String, Object> data = new LinkedHashMap<>();
      data.put("handoverId", toLong(col(r, "id")));
      data.put("handoverNo", toStr(col(r, "handover_no")));
      data.put("agreementId", toLong(col(r, "agreement_id")));
      data.put("handoverType", toStr(col(r, "handover_type")));
      data.put("status", toStr(col(r, "status")));
      data.put("signedFileId", col(r, "signed_file_id"));
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", data));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "AGREEMENT_UNAVAILABLE", "message", "App handover query unavailable", "traceId", tid));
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
