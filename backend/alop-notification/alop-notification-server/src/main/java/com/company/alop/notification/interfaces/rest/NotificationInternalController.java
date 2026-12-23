package com.company.alop.notification.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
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

/** Internal notification trigger endpoint for downstream ALOP services. */
@RestController
@RequestMapping("/internal/v1/notifications")
public class NotificationInternalController {

  private final NotificationDispatchService dispatchService;

  public NotificationInternalController(NotificationDispatchService dispatchService) {
    this.dispatchService = Objects.requireNonNull(dispatchService, "dispatchService must not be null");
  }

  public record InternalNotificationReq(
      String businessType, long businessId, String ruleCode, String triggerKey, Long explicitRecipientRefId) {}

  @PostMapping
  public ResponseEntity<Map<String, Object>> sendInternal(
      @RequestAttribute("alop.tenantContext") TenantContext actor,
      @RequestBody InternalNotificationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      String dedupKey = req.businessType() + ":" + req.businessId() + ":" + req.ruleCode() + ":" + req.triggerKey();
      String msgNo = "NMSG-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
      long id = dispatchService.enqueueIdempotent(
          actor.tenantId(), msgNo, "TRANSACTIONAL", req.businessType(), req.businessId(),
          req.ruleCode(), req.triggerKey(),
          req.explicitRecipientRefId() != null ? "EXPLICIT" : "CUSTOMER", dedupKey);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
      body.put("data", Map.of("messageId", id, "dedupKey", dedupKey, "status", "PENDING"));
      return ResponseEntity.ok(body);
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "NOTIFICATION_UNAVAILABLE", "message", "Notification dependency unavailable", "traceId", tid));
    }
  }
}
