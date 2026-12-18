package com.company.alop.notification.interfaces.rest;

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
import javax.sql.DataSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Customer-facing app-portal in-app notification endpoints (/api/app/v1/notifications/**). */
@RestController
@RequestMapping("/api/app/v1/notifications")
public class AppNotificationV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final DataSource dataSource;

  public AppNotificationV1Controller(DataSource dataSource) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  @GetMapping("/me")
  public ResponseEntity<Map<String, Object>> listMyNotifications(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @RequestParam(value = "unreadOnly", required = false) Boolean unreadOnly,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    String sql = "SELECT id, message_no, category, business_type, business_id, rule_code, status, created_at "
        + "FROM notification_message WHERE tenant_id = ?"
        + (Boolean.TRUE.equals(unreadOnly) ? " AND status <> 'READ'" : "")
        + " ORDER BY id DESC LIMIT 50";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      List<Map<String, Object>> items = new ArrayList<>();
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          row.put("notificationId", rs.getLong("id"));
          row.put("messageNo", rs.getString("message_no"));
          row.put("category", rs.getString("category"));
          row.put("businessType", rs.getString("business_type"));
          row.put("businessId", rs.getLong("business_id"));
          row.put("ruleCode", rs.getString("rule_code"));
          row.put("status", rs.getString("status"));
          row.put("createdAt", rs.getTimestamp("created_at").toInstant());
          items.add(row);
        }
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "NOTIFICATION_UNAVAILABLE", "message", "App notifications unavailable", "traceId", tid));
    }
  }

  @PostMapping("/{notificationId}/read")
  public ResponseEntity<Map<String, Object>> markRead(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @PathVariable("notificationId") long notificationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    Instant now = Instant.now();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE notification_message SET status = 'READ', completed_at = ?, updated_at = ? "
                 + "WHERE tenant_id = ? AND id = ?")) {
      ps.setTimestamp(1, Timestamp.from(now));
      ps.setTimestamp(2, Timestamp.from(now));
      ps.setLong(3, tenantId);
      ps.setLong(4, notificationId);
      if (ps.executeUpdate() != 1) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "NOTIFICATION_NOT_FOUND", "message", "Notification not found", "traceId", tid));
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid,
          "data", Map.of("notificationId", notificationId, "status", "READ")));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "NOTIFICATION_UNAVAILABLE", "message", "App mark read unavailable", "traceId", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
