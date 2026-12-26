package cc.ivera.alop.notification.interfaces.rest;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationMessageRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
      List<NotificationMessageRowEntity> rows = session.getMapper(NotificationMapper.class)
          .listMyMessages(tenantId, actor.userId(), unreadOnly);
      List<Map<String, Object>> items = new ArrayList<>(rows.size());
      for (NotificationMessageRowEntity r : rows) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("notificationId", r.getId());
        row.put("messageNo", r.getMessageNo());
        row.put("category", r.getCategory());
        row.put("businessType", r.getBusinessType());
        row.put("businessId", r.getBusinessId());
        row.put("ruleCode", r.getRuleCode());
        row.put("status", r.getStatus());
        row.put("createdAt", toInstant(r.getCreatedAt()));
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

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }
}
