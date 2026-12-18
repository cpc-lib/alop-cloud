package com.company.alop.crm.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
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

/** Customer-facing app-portal viewing & quotation endpoints (/api/app/v1/{viewings,quotations}). */
@RestController
@RequestMapping("/api/app/v1")
public class AppCrmV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final DataSource dataSource;
  private final AtomicLong idGen = new AtomicLong(System.currentTimeMillis() * 1000L);

  public AppCrmV1Controller(DataSource dataSource) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  public record CreateViewingReq(
      Long customerId, Long opportunityId, Instant appointmentTime,
      Long advisorId, String intentionLevel, List<Long> resourceUnitIds) {}

  @PostMapping("/viewings")
  public ResponseEntity<Map<String, Object>> createViewing(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @RequestBody CreateViewingReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    long customerId = req.customerId() != null ? req.customerId() : (actor != null ? actor.userId() : 0L);
    long viewingId = idGen.incrementAndGet();
    String viewingNo = "VW-" + viewingId;
    Instant appt = req.appointmentTime() != null ? req.appointmentTime() : Instant.now().plusSeconds(86400);
    long advisorId = req.advisorId() != null ? req.advisorId() : 1L;

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO viewing_appointment (id, tenant_id, viewing_no, customer_id, opportunity_id, "
                + "appointment_time, advisor_id, status, intention_level) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 'BOOKED', ?)")) {
          ps.setLong(1, viewingId);
          ps.setLong(2, tenantId);
          ps.setString(3, viewingNo);
          ps.setLong(4, customerId);
          if (req.opportunityId() == null) ps.setNull(5, java.sql.Types.BIGINT);
          else ps.setLong(5, req.opportunityId());
          ps.setTimestamp(6, Timestamp.from(appt));
          ps.setLong(7, advisorId);
          ps.setString(8, req.intentionLevel());
          ps.executeUpdate();
        }
        if (req.resourceUnitIds() != null) {
          for (Long resId : req.resourceUnitIds()) {
            try (PreparedStatement rps = conn.prepareStatement(
                "INSERT INTO viewing_resource_relation (tenant_id, viewing_id, resource_unit_id) VALUES (?, ?, ?)")) {
              rps.setLong(1, tenantId);
              rps.setLong(2, viewingId);
              rps.setLong(3, resId);
              rps.executeUpdate();
            }
          }
        }
        conn.commit();
        committed = true;
        return ResponseEntity.ok(Map.of(
            "code", "0", "message", "success", "traceId", tid,
            "data", Map.of("viewingId", viewingId, "viewingNo", viewingNo, "status", "BOOKED", "appointmentTime", appt)));
      } catch (SQLException | RuntimeException ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "CRM_UNAVAILABLE", "message", "App viewing create unavailable", "traceId", tid));
    }
  }

  @GetMapping("/viewings/me")
  public ResponseEntity<Map<String, Object>> listMyViewings(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, viewing_no, customer_id, appointment_time, advisor_id, status, intention_level "
                 + "FROM viewing_appointment WHERE tenant_id = ? ORDER BY id DESC LIMIT 50")) {
      ps.setLong(1, tenantId);
      List<Map<String, Object>> items = new ArrayList<>();
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("viewingId", rs.getLong("id"));
          m.put("viewingNo", rs.getString("viewing_no"));
          m.put("customerId", rs.getLong("customer_id"));
          m.put("appointmentTime", rs.getTimestamp("appointment_time").toInstant());
          m.put("advisorId", rs.getLong("advisor_id"));
          m.put("status", rs.getString("status"));
          m.put("intentionLevel", rs.getString("intention_level"));
          items.add(m);
        }
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "CRM_UNAVAILABLE", "message", "App viewings list unavailable", "traceId", tid));
    }
  }

  @GetMapping("/quotations/{quotationId}")
  public ResponseEntity<Map<String, Object>> getQuotation(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @PathVariable("quotationId") long quotationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT q.id, q.quotation_no, q.customer_id, q.opportunity_id, q.current_version_no, q.status, "
                 + "v.id AS version_id, v.currency, v.valid_from, v.valid_until, v.total_amount, v.deposit_amount "
                 + "FROM quotation q LEFT JOIN quotation_version v ON q.id = v.quotation_id "
                 + "AND q.current_version_no = v.version_no AND q.tenant_id = v.tenant_id "
                 + "WHERE q.tenant_id = ? AND q.id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, quotationId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return ResponseEntity.status(HttpStatus.NOT_FOUND)
              .body(Map.of("code", "QUOTATION_NOT_FOUND", "message", "Quotation not found", "traceId", tid));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("quotationId", rs.getLong("id"));
        data.put("quotationNo", rs.getString("quotation_no"));
        data.put("customerId", rs.getLong("customer_id"));
        data.put("opportunityId", rs.getLong("opportunity_id"));
        data.put("currentVersionNo", rs.getInt("current_version_no"));
        data.put("quotationVersionId", rs.getObject("version_id"));
        data.put("status", rs.getString("status"));
        data.put("currency", rs.getString("currency"));
        data.put("totalAmount", rs.getBigDecimal("total_amount"));
        data.put("depositAmount", rs.getBigDecimal("deposit_amount"));
        return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", data));
      }
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "CRM_UNAVAILABLE", "message", "App quotation query unavailable", "traceId", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
