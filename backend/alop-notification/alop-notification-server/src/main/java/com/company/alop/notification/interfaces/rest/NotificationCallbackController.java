package com.company.alop.notification.interfaces.rest;

import com.company.alop.notification.application.service.NotificationManagementService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Provider webhook callbacks for SMS and email delivery receipts with fail-closed HMAC verification. */
@RestController
@RequestMapping("/callbacks/notification")
public class NotificationCallbackController {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  public static final String SIGNATURE_HEADER = "X-Callback-Signature";

  private final NotificationManagementService managementService;
  private final String callbackSecret;

  public NotificationCallbackController(NotificationManagementService managementService) {
    this(managementService, "");
  }

  @Autowired
  public NotificationCallbackController(
      NotificationManagementService managementService,
      @Value("${alop.notification.callback.secret:}") String callbackSecret) {
    this.managementService = Objects.requireNonNull(managementService, "managementService must not be null");
    this.callbackSecret = callbackSecret == null ? "" : callbackSecret.trim();
  }

  @PostMapping("/sms/{providerCode}")
  public ResponseEntity<Map<String, Object>> smsCallback(
      @PathVariable("providerCode") String providerCode,
      @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
      @RequestBody String rawBody) {
    return handle("SMS", providerCode, signature, rawBody);
  }

  @PostMapping("/email/{providerCode}")
  public ResponseEntity<Map<String, Object>> emailCallback(
      @PathVariable("providerCode") String providerCode,
      @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
      @RequestBody String rawBody) {
    return handle("EMAIL", providerCode, signature, rawBody);
  }

  private ResponseEntity<Map<String, Object>> handle(
      String channel, String providerCode, String signature, String rawBody) {
    if (callbackSecret.isEmpty()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "CALLBACK_VERIFIER_NOT_CONFIGURED",
              "message", "Notification callback HMAC verifier secret is not configured"));
    }
    if (rawBody == null || signature == null || signature.isBlank()) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(Map.of("code", "INVALID_SIGNATURE", "message", "Missing callback signature"));
    }
    String expected = hmacSha256Hex(callbackSecret, rawBody);
    byte[] actualBytes = signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8);
    byte[] expectedBytes = expected.getBytes(StandardCharsets.UTF_8);
    if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(Map.of("code", "INVALID_SIGNATURE", "message", "Callback signature verification failed"));
    }
    try {
      Map<String, Object> payload = MAPPER.readValue(rawBody, new TypeReference<>() {});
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
    } catch (Exception ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_PAYLOAD", "message", "Malformed callback payload"));
    }
  }

  static String hmacSha256Hex(String secret, String payload) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to compute HMAC-SHA256", ex);
    }
  }
}
