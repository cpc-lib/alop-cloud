package com.company.alop.agreement.interfaces.rest;

import com.company.alop.agreement.application.service.AgreementLifecycleService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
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
  private final DataSource dataSource;

  public AppAgreementV1Controller(AgreementLifecycleService lifecycleService, DataSource dataSource) {
    this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  public record AppSignReq(Integer version, String requestId) {}

  @GetMapping("/agreements/me")
  public ResponseEntity<Map<String, Object>> listMyAgreements(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, agreement_no, agreement_type, customer_id, start_time, end_time, currency, "
                 + "total_amount, deposit_amount, status, version FROM agreement "
                 + "WHERE tenant_id = ? AND customer_id = ? ORDER BY id DESC LIMIT 50")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, actor.userId());
      List<Map<String, Object>> items = new ArrayList<>();
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          row.put("agreementId", rs.getLong("id"));
          row.put("agreementNo", rs.getString("agreement_no"));
          row.put("agreementType", rs.getString("agreement_type"));
          row.put("customerId", rs.getLong("customer_id"));
          row.put("startTime", rs.getTimestamp("start_time").toInstant());
          row.put("endTime", rs.getTimestamp("end_time").toInstant());
          row.put("currency", rs.getString("currency"));
          row.put("totalAmount", rs.getBigDecimal("total_amount"));
          row.put("depositAmount", rs.getBigDecimal("deposit_amount"));
          row.put("status", rs.getString("status"));
          row.put("version", rs.getInt("version"));
          items.add(row);
        }
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (SQLException | RuntimeException ex) {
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
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT h.id, h.handover_no, h.agreement_id, h.handover_type, h.planned_at, h.completed_at, "
                 + "h.status, h.signed_file_id "
                 + "FROM handover_order h JOIN agreement a ON a.id = h.agreement_id AND a.tenant_id = h.tenant_id "
                 + "WHERE h.tenant_id = ? AND h.id = ? AND a.customer_id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, handoverId);
      ps.setLong(3, actor.userId());
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return ResponseEntity.status(HttpStatus.NOT_FOUND)
              .body(Map.of("code", "HANDOVER_NOT_FOUND", "message", "Handover not found", "traceId", tid));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("handoverId", rs.getLong("id"));
        data.put("handoverNo", rs.getString("handover_no"));
        data.put("agreementId", rs.getLong("agreement_id"));
        data.put("handoverType", rs.getString("handover_type"));
        data.put("status", rs.getString("status"));
        data.put("signedFileId", rs.getObject("signed_file_id"));
        return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", data));
      }
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "AGREEMENT_UNAVAILABLE", "message", "App handover query unavailable", "traceId", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
