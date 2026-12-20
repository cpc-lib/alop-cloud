package com.company.alop.notification.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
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
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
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

  private final SqlSessionFactory sqlSessionFactory;

  public AppNotificationV1Controller(DataSource dataSource) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(NotificationMapper.class),
        List.of("mapper/NotificationMapper.xml")));
  }

  @Autowired
  public AppNotificationV1Controller(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @GetMapping("/me")
  public ResponseEntity<Map<String, Object>> listMyNotifications(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "unreadOnly", required = false) Boolean unreadOnly,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(NotificationMapper.class)
          .listMyMessages(tenantId, actor.userId(), unreadOnly);
      List<Map<String, Object>> items = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("notificationId", toLong(col(r, "id")));
        row.put("messageNo", toStr(col(r, "message_no")));
        row.put("category", toStr(col(r, "category")));
        row.put("businessType", toStr(col(r, "business_type")));
        row.put("businessId", toLong(col(r, "business_id")));
        row.put("ruleCode", toStr(col(r, "rule_code")));
        row.put("status", toStr(col(r, "status")));
        row.put("createdAt", toInstant(col(r, "created_at")));
        items.add(row);
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "NOTIFICATION_UNAVAILABLE", "message", "App notifications unavailable", "traceId", tid));
    }
  }

  @PostMapping("/{notificationId}/read")
  public ResponseEntity<Map<String, Object>> markRead(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("notificationId") long notificationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    LocalDateTime now = LocalDateTime.ofInstant(Instant.now(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      int updated = session.getMapper(NotificationMapper.class)
          .markMessageRead(tenantId, notificationId, actor.userId(), now, now);
      if (updated != 1) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "NOTIFICATION_NOT_FOUND", "message", "Notification not found", "traceId", tid));
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid,
          "data", Map.of("notificationId", notificationId, "status", "READ")));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "NOTIFICATION_UNAVAILABLE", "message", "App mark read unavailable", "traceId", tid));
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

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static Instant toInstant(Object val) {
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    return val == null ? null : Instant.parse(String.valueOf(val));
  }
}
