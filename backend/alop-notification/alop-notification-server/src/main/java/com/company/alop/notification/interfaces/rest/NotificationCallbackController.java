package com.company.alop.notification.interfaces.rest;

import com.company.alop.notification.application.service.NotificationManagementService;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Provider webhook callbacks for SMS and email delivery receipts. */
@RestController
@RequestMapping("/callbacks/notification")
public class NotificationCallbackController {

  private final NotificationManagementService managementService;

  public NotificationCallbackController(NotificationManagementService managementService) {
    this.managementService = Objects.requireNonNull(managementService, "managementService must not be null");
  }

  @PostMapping("/sms/{providerCode}")
  public ResponseEntity<Map<String, Object>> smsCallback(
      @PathVariable("providerCode") String providerCode,
      @RequestBody Map<String, Object> payload) {
    return handle("SMS", providerCode, payload);
  }

  @PostMapping("/email/{providerCode}")
  public ResponseEntity<Map<String, Object>> emailCallback(
      @PathVariable("providerCode") String providerCode,
      @RequestBody Map<String, Object> payload) {
    return handle("EMAIL", providerCode, payload);
  }

  private ResponseEntity<Map<String, Object>> handle(
      String channel, String providerCode, Map<String, Object> payload) {
    try {
      Object msgIdObj = payload != null ? payload.get("providerMessageId") : null;
      Object statusObj = payload != null ? payload.get("status") : null;
      return ResponseEntity.ok(managementService.processProviderCallback(
          channel,
          providerCode,
          msgIdObj != null ? String.valueOf(msgIdObj) : null,
          statusObj != null ? String.valueOf(statusObj) : "DELIVERED"));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "NOTIFICATION_UNAVAILABLE", "message", "Notification callback error"));
    }
  }
}
