package com.company.alop.notification.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.notification.application.service.NotificationDispatchService;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "NOTIFICATION")
@RequestMapping("/api/admin/v1/notifications")
public class NotificationV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final NotificationDispatchService service;

  public NotificationV1Controller(NotificationDispatchService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record EnqueueNotificationReq(
      String messageNo, String category, String businessType, long businessId,
      String ruleCode, String triggerKey, String recipientRefType, String dedupKey) {}

  @RequirePermission("notification:delivery:retry")
  @PostMapping("/enqueue")
  public ResponseEntity<Map<String, Object>> enqueue(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody EnqueueNotificationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      long id = service.enqueueIdempotent(actor.tenantId(), req.messageNo(), req.category(),
          req.businessType(), req.businessId(), req.ruleCode(), req.triggerKey(),
          req.recipientRefType(), req.dedupKey());
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
      body.put("data", Map.of("messageId", id));
      return ResponseEntity.ok(body);
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "NOTIFICATION_UNAVAILABLE", "message", "Notification dependency unavailable", "traceId", tid));
    }
  }
}
