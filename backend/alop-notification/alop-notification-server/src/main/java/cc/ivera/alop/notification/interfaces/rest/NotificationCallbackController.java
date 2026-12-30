package cc.ivera.alop.notification.interfaces.rest;

import cc.ivera.alop.framework.security.CallbackReplayGuard;
import cc.ivera.alop.framework.security.CallbackReplayGuard.CallbackReplayStoreException;
import cc.ivera.alop.framework.security.CallbackSecretResolver;
import cc.ivera.alop.framework.security.InMemoryCallbackReplayGuard;
import cc.ivera.alop.notification.application.service.NotificationManagementService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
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
  public static final String TIMESTAMP_HEADER = "X-Callback-Timestamp";
  public static final String NONCE_HEADER = "X-Callback-Nonce";
  public static final String KEY_ID_HEADER = "X-Callback-Key-Id";

  private final NotificationManagementService managementService;
  private final CallbackSecretResolver secretResolver;
  private final boolean requireTimestamp;
  private final long toleranceSeconds;
  private final Clock clock;
  private final CallbackReplayGuard replayGuard;

  public NotificationCallbackController(NotificationManagementService managementService) {
    this(managementService, new CallbackSecretResolver(""), false, 300L, Clock.systemUTC(), new InMemoryCallbackReplayGuard());
  }

  public NotificationCallbackController(NotificationManagementService managementService, String callbackSecret) {
    this(managementService, new CallbackSecretResolver(callbackSecret), false, 300L, Clock.systemUTC(), new InMemoryCallbackReplayGuard());
  }

  @Autowired
  public NotificationCallbackController(
      NotificationManagementService managementService,
      CallbackSecretResolver secretResolver,
      @Value("${alop.notification.callback.require-timestamp:false}") boolean requireTimestamp,
      @Value("${alop.notification.callback.tolerance-seconds:300}") long toleranceSeconds,
      CallbackReplayGuard replayGuard) {
    this(managementService, secretResolver, requireTimestamp, toleranceSeconds, Clock.systemUTC(), replayGuard);
  }

  NotificationCallbackController(
      NotificationManagementService managementService,
      String callbackSecret,
      boolean requireTimestamp,
      long toleranceSeconds,
      Clock clock) {
    this(managementService, new CallbackSecretResolver(callbackSecret), requireTimestamp, toleranceSeconds, clock,
        new InMemoryCallbackReplayGuard(10_000, clock));
  }

  NotificationCallbackController(
      NotificationManagementService managementService,
      String callbackSecret,
      boolean requireTimestamp,
      long toleranceSeconds,
      Clock clock,
      CallbackReplayGuard replayGuard) {
    this(managementService, new CallbackSecretResolver(callbackSecret), requireTimestamp, toleranceSeconds, clock, replayGuard);
  }

  NotificationCallbackController(
      NotificationManagementService managementService,
      CallbackSecretResolver secretResolver,
      boolean requireTimestamp,
      long toleranceSeconds,
      Clock clock,
      CallbackReplayGuard replayGuard) {
    this.managementService = Objects.requireNonNull(managementService, "managementService must not be null");
    this.secretResolver = Objects.requireNonNull(secretResolver, "secretResolver must not be null");
    this.requireTimestamp = requireTimestamp;
    this.toleranceSeconds = Math.max(1L, toleranceSeconds);
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.replayGuard = Objects.requireNonNull(replayGuard, "replayGuard must not be null");
  }

  public record CallbackPayload(String providerMessageId, String status) {}
  public record CallbackResponse(
      Boolean updated, String status, String channel, String providerCode, String code, String message) {
    static CallbackResponse error(String code, String message) {
      return new CallbackResponse(null, null, null, null, code, message);
    }

    static CallbackResponse fromMap(Map<String, Object> result) {
      Boolean updated = result != null && result.get("updated") instanceof Boolean b ? b : null;
      String status = result != null && result.get("status") != null ? String.valueOf(result.get("status")) : null;
      String channel = result != null && result.get("channel") != null ? String.valueOf(result.get("channel")) : null;
      String providerCode = result != null && result.get("providerCode") != null ? String.valueOf(result.get("providerCode")) : null;
      return new CallbackResponse(updated, status, channel, providerCode, null, null);
    }
  }

  @PostMapping("/sms/{providerCode}")
  public ResponseEntity<CallbackResponse> smsCallback(
      @PathVariable("providerCode") String providerCode,
      @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
      @RequestHeader(value = TIMESTAMP_HEADER, required = false) String timestamp,
      @RequestHeader(value = NONCE_HEADER, required = false) String nonce,
      @RequestHeader(value = KEY_ID_HEADER, required = false) String keyId,
      @RequestBody String rawBody) {
    return handle("SMS", providerCode, signature, timestamp, nonce, keyId, rawBody);
  }

  ResponseEntity<CallbackResponse> smsCallback(
      String providerCode, String signature, String timestamp, String nonce, String rawBody) {
    return handle("SMS", providerCode, signature, timestamp, nonce, null, rawBody);
  }

  ResponseEntity<CallbackResponse> smsCallback(String providerCode, String signature, String rawBody) {
    return handle("SMS", providerCode, signature, null, null, null, rawBody);
  }

  @PostMapping("/email/{providerCode}")
  public ResponseEntity<CallbackResponse> emailCallback(
      @PathVariable("providerCode") String providerCode,
      @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
      @RequestHeader(value = TIMESTAMP_HEADER, required = false) String timestamp,
      @RequestHeader(value = NONCE_HEADER, required = false) String nonce,
      @RequestHeader(value = KEY_ID_HEADER, required = false) String keyId,
      @RequestBody String rawBody) {
    return handle("EMAIL", providerCode, signature, timestamp, nonce, keyId, rawBody);
  }

  private ResponseEntity<CallbackResponse> handle(
      String channel, String providerCode, String signature, String timestamp, String nonce, String keyId, String rawBody) {
    if (!secretResolver.isConfigured()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(CallbackResponse.error("CALLBACK_VERIFIER_NOT_CONFIGURED",
              "Notification callback HMAC verifier secret is not configured"));
    }
    if (rawBody == null || signature == null || signature.isBlank()) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(CallbackResponse.error("INVALID_SIGNATURE", "Missing callback signature"));
    }
    String tsTrim = timestamp == null ? "" : timestamp.trim();
    String nonceTrim = nonce == null ? "" : nonce.trim();
    if (tsTrim.isEmpty() && (!nonceTrim.isEmpty() || requireTimestamp)) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(CallbackResponse.error("TIMESTAMP_REQUIRED", "Callback timestamp header is required"));
    }
    String signedPayload = rawBody;
    long nowSec = clock.instant().getEpochSecond();
    if (!tsTrim.isEmpty()) {
      if (!tsTrim.matches("[0-9]{1,18}")) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(CallbackResponse.error("TIMESTAMP_EXPIRED", "Invalid callback timestamp"));
      }
      long tsSec = Long.parseLong(tsTrim);
      if (Math.abs(nowSec - tsSec) > toleranceSeconds) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(CallbackResponse.error("TIMESTAMP_EXPIRED", "Callback timestamp outside allowed window"));
      }
      signedPayload = nonceTrim.isEmpty()
          ? tsTrim + "." + rawBody
          : tsTrim + "." + nonceTrim + "." + rawBody;
    }
    byte[] actualBytes = signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8);
    boolean matched = false;
    for (String candidateSecret : secretResolver.resolveCandidates(keyId)) {
      String expected = hmacSha256Hex(candidateSecret, signedPayload);
      if (MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actualBytes)) {
        matched = true;
        break;
      }
    }
    if (!matched) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(CallbackResponse.error("INVALID_SIGNATURE", "Callback signature verification failed"));
    }
    if (!nonceTrim.isEmpty()) {
      boolean acquired;
      try {
        acquired = replayGuard.tryAcquire(nonceTrim, Duration.ofSeconds(toleranceSeconds));
      } catch (CallbackReplayStoreException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(CallbackResponse.error("REPLAY_STORE_UNAVAILABLE", "Callback replay guard unavailable"));
      }
      if (!acquired) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(CallbackResponse.error("REPLAY_DETECTED", "Duplicate callback nonce"));
      }
    }
    try {
      Map<String, Object> payload = MAPPER.readValue(rawBody, new TypeReference<>() {});
      Object msgIdObj = payload != null ? payload.get("providerMessageId") : null;
      Object statusObj = payload != null ? payload.get("status") : null;
      Map<String, Object> result = managementService.processProviderCallback(
          channel,
          providerCode,
          msgIdObj != null ? String.valueOf(msgIdObj) : null,
          statusObj != null ? String.valueOf(statusObj) : "DELIVERED");
      return ResponseEntity.ok(CallbackResponse.fromMap(result));
    } catch (SQLException | RuntimeException ex) {
      if (!nonceTrim.isEmpty()) {
        try {
          replayGuard.release(nonceTrim);
        } catch (RuntimeException ignored) {
          // Best-effort release so transient store error never masks the 503 response.
        }
      }
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(CallbackResponse.error("NOTIFICATION_UNAVAILABLE", "Notification callback error"));
    } catch (Exception ex) {
      return ResponseEntity.badRequest()
          .body(CallbackResponse.error("INVALID_PAYLOAD", "Malformed callback payload"));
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
