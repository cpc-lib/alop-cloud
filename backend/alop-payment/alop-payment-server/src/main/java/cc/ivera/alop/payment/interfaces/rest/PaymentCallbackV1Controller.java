package cc.ivera.alop.payment.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.security.CallbackPublicKeyResolver;
import cc.ivera.alop.framework.security.CallbackReplayGuard;
import cc.ivera.alop.framework.security.CallbackReplayGuard.CallbackReplayStoreException;
import cc.ivera.alop.framework.security.CallbackSecretResolver;
import cc.ivera.alop.framework.security.InMemoryCallbackReplayGuard;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService.MerchantCallbackBinding;
import cc.ivera.alop.payment.application.service.TenantMerchantCallbackKeyResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.ObjectProvider;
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

/** Provider-signed callback endpoints (/api/callback/v1/payments|refunds/{channel}) with fail-closed HMAC verification. */
@RestController
@RequestMapping("/api/callback/v1")
public class PaymentCallbackV1Controller {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  public static final String SIGNATURE_HEADER = "X-Callback-Signature";
  public static final String SIGNATURE_ALG_HEADER = "X-Callback-Signature-Alg";
  public static final String TIMESTAMP_HEADER = "X-Callback-Timestamp";
  public static final String NONCE_HEADER = "X-Callback-Nonce";
  public static final String KEY_ID_HEADER = "X-Callback-Key-Id";

  private static final CallbackPublicKeyResolver EMPTY_PUBLIC_KEYS =
      new CallbackPublicKeyResolver("", "", Map.of());

  private final PaymentLifecycleService lifecycleService;
  private final CallbackSecretResolver secretResolver;
  private final CallbackPublicKeyResolver publicKeyResolver;
  private final TenantMerchantCallbackKeyResolver tenantDirectKeyResolver;
  private final boolean requireTimestamp;
  private final long toleranceSeconds;
  private final Clock clock;
  private final CallbackReplayGuard replayGuard;
  private final MeterRegistry meterRegistry;

  public PaymentCallbackV1Controller(PaymentLifecycleService lifecycleService) {
    this(lifecycleService, new CallbackSecretResolver(""), EMPTY_PUBLIC_KEYS, TenantMerchantCallbackKeyResolver.noop(), false, 300L, Clock.systemUTC(), new InMemoryCallbackReplayGuard(), null);
  }

  public PaymentCallbackV1Controller(PaymentLifecycleService lifecycleService, String callbackSecret) {
    this(lifecycleService, new CallbackSecretResolver(callbackSecret), EMPTY_PUBLIC_KEYS, TenantMerchantCallbackKeyResolver.noop(), false, 300L, Clock.systemUTC(), new InMemoryCallbackReplayGuard(), null);
  }

  @Autowired
  public PaymentCallbackV1Controller(
      PaymentLifecycleService lifecycleService,
      CallbackSecretResolver secretResolver,
      @Value("${alop.payment.callback.require-timestamp:false}") boolean requireTimestamp,
      @Value("${alop.payment.callback.tolerance-seconds:300}") long toleranceSeconds,
      CallbackReplayGuard replayGuard,
      ObjectProvider<MeterRegistry> meterRegistryProvider,
      ObjectProvider<CallbackPublicKeyResolver> publicKeyResolverProvider,
      ObjectProvider<TenantMerchantCallbackKeyResolver> tenantDirectKeyResolverProvider) {
    this(lifecycleService, secretResolver,
        publicKeyResolverProvider == null || publicKeyResolverProvider.getIfAvailable() == null
            ? EMPTY_PUBLIC_KEYS : publicKeyResolverProvider.getIfAvailable(),
        tenantDirectKeyResolverProvider == null || tenantDirectKeyResolverProvider.getIfAvailable() == null
            ? TenantMerchantCallbackKeyResolver.noop() : tenantDirectKeyResolverProvider.getIfAvailable(),
        requireTimestamp, toleranceSeconds, Clock.systemUTC(), replayGuard,
        meterRegistryProvider == null ? null : meterRegistryProvider.getIfAvailable());
  }

  PaymentCallbackV1Controller(
      PaymentLifecycleService lifecycleService,
      String callbackSecret,
      boolean requireTimestamp,
      long toleranceSeconds,
      Clock clock) {
    this(lifecycleService, new CallbackSecretResolver(callbackSecret), EMPTY_PUBLIC_KEYS, TenantMerchantCallbackKeyResolver.noop(), requireTimestamp, toleranceSeconds, clock,
        new InMemoryCallbackReplayGuard(10_000, clock), null);
  }

  PaymentCallbackV1Controller(
      PaymentLifecycleService lifecycleService,
      String callbackSecret,
      boolean requireTimestamp,
      long toleranceSeconds,
      Clock clock,
      CallbackReplayGuard replayGuard) {
    this(lifecycleService, new CallbackSecretResolver(callbackSecret), EMPTY_PUBLIC_KEYS, TenantMerchantCallbackKeyResolver.noop(), requireTimestamp, toleranceSeconds, clock, replayGuard, null);
  }

  PaymentCallbackV1Controller(
      PaymentLifecycleService lifecycleService,
      CallbackSecretResolver secretResolver,
      boolean requireTimestamp,
      long toleranceSeconds,
      Clock clock,
      CallbackReplayGuard replayGuard) {
    this(lifecycleService, secretResolver, EMPTY_PUBLIC_KEYS, TenantMerchantCallbackKeyResolver.noop(), requireTimestamp, toleranceSeconds, clock, replayGuard, null);
  }

  PaymentCallbackV1Controller(
      PaymentLifecycleService lifecycleService,
      CallbackSecretResolver secretResolver,
      boolean requireTimestamp,
      long toleranceSeconds,
      Clock clock,
      CallbackReplayGuard replayGuard,
      MeterRegistry meterRegistry) {
    this(lifecycleService, secretResolver, EMPTY_PUBLIC_KEYS, TenantMerchantCallbackKeyResolver.noop(), requireTimestamp, toleranceSeconds, clock, replayGuard, meterRegistry);
  }

  PaymentCallbackV1Controller(
      PaymentLifecycleService lifecycleService,
      CallbackSecretResolver secretResolver,
      CallbackPublicKeyResolver publicKeyResolver,
      boolean requireTimestamp,
      long toleranceSeconds,
      Clock clock,
      CallbackReplayGuard replayGuard,
      MeterRegistry meterRegistry) {
    this(lifecycleService, secretResolver, publicKeyResolver, TenantMerchantCallbackKeyResolver.noop(),
        requireTimestamp, toleranceSeconds, clock, replayGuard, meterRegistry);
  }

  PaymentCallbackV1Controller(
      PaymentLifecycleService lifecycleService,
      CallbackSecretResolver secretResolver,
      CallbackPublicKeyResolver publicKeyResolver,
      TenantMerchantCallbackKeyResolver tenantDirectKeyResolver,
      boolean requireTimestamp,
      long toleranceSeconds,
      Clock clock,
      CallbackReplayGuard replayGuard,
      MeterRegistry meterRegistry) {
    this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService must not be null");
    this.secretResolver = Objects.requireNonNull(secretResolver, "secretResolver must not be null");
    this.publicKeyResolver = Objects.requireNonNull(publicKeyResolver, "publicKeyResolver must not be null");
    this.tenantDirectKeyResolver = tenantDirectKeyResolver == null
        ? TenantMerchantCallbackKeyResolver.noop() : tenantDirectKeyResolver;
    this.requireTimestamp = requireTimestamp;
    this.toleranceSeconds = Math.max(1L, toleranceSeconds);
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.replayGuard = Objects.requireNonNull(replayGuard, "replayGuard must not be null");
    this.meterRegistry = meterRegistry;
  }

  public record PaymentCbReq(
      String paymentNo, String channelTradeNo, BigDecimal amount, String currency,
      boolean signatureValid, String bodyHash, String merchantId, String appId) {}

  public record RefundCbReq(
      String refundNo, String providerRefundNo, BigDecimal amount,
      boolean signatureValid, String bodyHash) {}

  public record CallbackResponse(
      String ack, String result, String paymentNo, String refundNo, String code, String message) {
    static CallbackResponse fromMap(Map<String, Object> m) {
      return new CallbackResponse(
          m.get("ack") == null ? null : String.valueOf(m.get("ack")),
          m.get("result") == null ? null : String.valueOf(m.get("result")),
          m.get("paymentNo") == null ? null : String.valueOf(m.get("paymentNo")),
          m.get("refundNo") == null ? null : String.valueOf(m.get("refundNo")),
          m.get("code") == null ? null : String.valueOf(m.get("code")),
          m.get("message") == null ? null : String.valueOf(m.get("message")));
    }

    static CallbackResponse error(String code, String message) {
      return new CallbackResponse(null, null, null, null, code, message);
    }
  }

  @PostMapping("/payments/{channel}")
  public ResponseEntity<CallbackResponse> paymentCallback(
      @PathVariable("channel") String channel,
      @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
      @RequestHeader(value = SIGNATURE_ALG_HEADER, required = false) String signatureAlg,
      @RequestHeader(value = TIMESTAMP_HEADER, required = false) String timestamp,
      @RequestHeader(value = NONCE_HEADER, required = false) String nonce,
      @RequestHeader(value = KEY_ID_HEADER, required = false) String keyId,
      @RequestBody String rawBody) {
    return paymentCallbackInternal(channel, signature, signatureAlg, timestamp, nonce, keyId, rawBody);
  }

  ResponseEntity<CallbackResponse> paymentCallback(
      String channel, String signature, String timestamp, String nonce, String keyId, String rawBody) {
    return paymentCallbackInternal(channel, signature, null, timestamp, nonce, keyId, rawBody);
  }

  ResponseEntity<CallbackResponse> paymentCallback(
      String channel, String signature, String timestamp, String nonce, String rawBody) {
    return paymentCallbackInternal(channel, signature, null, timestamp, nonce, null, rawBody);
  }

  ResponseEntity<CallbackResponse> paymentCallback(
      String channel, String signature, String rawBody) {
    return paymentCallbackInternal(channel, signature, null, null, null, null, rawBody);
  }

  private ResponseEntity<CallbackResponse> paymentCallbackInternal(
      String channel, String signature, String signatureAlg, String timestamp, String nonce, String keyId, String rawBody) {
    Optional<MerchantCallbackBinding> directBinding = lookupDirectBinding("payment", "paymentNo", rawBody);
    ResponseEntity<CallbackResponse> denied =
        verifySignature("payment", rawBody, signature, signatureAlg, timestamp, nonce, keyId, directBinding);
    if (denied != null) {
      return denied;
    }
    try {
      PaymentCbReq req = MAPPER.readValue(rawBody, PaymentCbReq.class);
      // Never trust caller-supplied signatureValid or bodyHash; compute bodyHash from verified wire payload.
      String computedHash = sha256Hex(rawBody);
      Map<String, Object> result = lifecycleService.handlePaymentCallback(
          channel, req.paymentNo(), req.channelTradeNo(), req.amount(), req.currency(),
          true, computedHash, req.merchantId(), req.appId());
      recordCallback("payment", "accepted");
      return ResponseEntity.ok(CallbackResponse.fromMap(result));
    } catch (BusinessException ex) {
      recordCallback("payment", "business_error");
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(CallbackResponse.error(ex.error().code(), ex.getMessage()));
    } catch (SQLException | RuntimeException ex) {
      releaseNonceBestEffort(nonce);
      recordCallback("payment", "dependency_error");
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(CallbackResponse.error("PAYMENT_UNAVAILABLE", "Callback dependency unavailable"));
    } catch (Exception ex) {
      recordCallback("payment", "invalid_payload");
      return ResponseEntity.badRequest()
          .body(CallbackResponse.error("INVALID_PAYLOAD", "Malformed callback payload"));
    }
  }

  @PostMapping("/refunds/{channel}")
  public ResponseEntity<CallbackResponse> refundCallback(
      @PathVariable("channel") String channel,
      @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
      @RequestHeader(value = SIGNATURE_ALG_HEADER, required = false) String signatureAlg,
      @RequestHeader(value = TIMESTAMP_HEADER, required = false) String timestamp,
      @RequestHeader(value = NONCE_HEADER, required = false) String nonce,
      @RequestHeader(value = KEY_ID_HEADER, required = false) String keyId,
      @RequestBody String rawBody) {
    return refundCallbackInternal(channel, signature, signatureAlg, timestamp, nonce, keyId, rawBody);
  }

  ResponseEntity<CallbackResponse> refundCallback(
      String channel, String signature, String timestamp, String nonce, String keyId, String rawBody) {
    return refundCallbackInternal(channel, signature, null, timestamp, nonce, keyId, rawBody);
  }

  ResponseEntity<CallbackResponse> refundCallback(
      String channel, String signature, String rawBody) {
    return refundCallbackInternal(channel, signature, null, null, null, null, rawBody);
  }

  private ResponseEntity<CallbackResponse> refundCallbackInternal(
      String channel, String signature, String signatureAlg, String timestamp, String nonce, String keyId, String rawBody) {
    Optional<MerchantCallbackBinding> directBinding = lookupDirectBinding("refund", "refundNo", rawBody);
    ResponseEntity<CallbackResponse> denied =
        verifySignature("refund", rawBody, signature, signatureAlg, timestamp, nonce, keyId, directBinding);
    if (denied != null) {
      return denied;
    }
    try {
      RefundCbReq req = MAPPER.readValue(rawBody, RefundCbReq.class);
      String computedHash = sha256Hex(rawBody);
      Map<String, Object> result = lifecycleService.handleRefundCallback(
          channel, req.refundNo(), req.providerRefundNo(), req.amount(),
          true, computedHash);
      recordCallback("refund", "accepted");
      return ResponseEntity.ok(CallbackResponse.fromMap(result));
    } catch (BusinessException ex) {
      recordCallback("refund", "business_error");
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(CallbackResponse.error(ex.error().code(), ex.getMessage()));
    } catch (SQLException | RuntimeException ex) {
      releaseNonceBestEffort(nonce);
      recordCallback("refund", "dependency_error");
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(CallbackResponse.error("PAYMENT_UNAVAILABLE", "Callback dependency unavailable"));
    } catch (Exception ex) {
      recordCallback("refund", "invalid_payload");
      return ResponseEntity.badRequest()
          .body(CallbackResponse.error("INVALID_PAYLOAD", "Malformed callback payload"));
    }
  }

  /**
   * Read-only lookup of a {@code TENANT_DIRECT} merchant binding from {@code paymentNo} / {@code refundNo}.
   * Never trusts any tenant identifier in the callback payload and never mutates state.
   */
  private Optional<MerchantCallbackBinding> lookupDirectBinding(String kind, String fieldName, String rawBody) {
    if (rawBody == null || rawBody.isBlank()) {
      return Optional.empty();
    }
    try {
      JsonNode node = MAPPER.readTree(rawBody);
      String docNo = node == null ? "" : node.path(fieldName).asText("").trim();
      if (docNo.isEmpty()) {
        return Optional.empty();
      }
      Optional<MerchantCallbackBinding> binding = "refund".equals(kind)
          ? lifecycleService.findRefundCallbackBinding(docNo)
          : lifecycleService.findPaymentCallbackBinding(docNo);
      return binding.filter(MerchantCallbackBinding::isTenantDirect);
    } catch (Exception ignored) {
      return Optional.empty();
    }
  }

  private void releaseNonceBestEffort(String nonce) {
    String trimmed = nonce == null ? "" : nonce.trim();
    if (!trimmed.isEmpty()) {
      try {
        replayGuard.release(trimmed);
      } catch (RuntimeException ignored) {
        // Never mask 503 response on replay-store outage.
      }
    }
  }

  private void recordCallback(String kind, String outcome) {
    if (meterRegistry != null) {
      meterRegistry.counter("alop.payment.callback.requests", "kind", kind, "outcome", outcome).increment();
    }
  }

  private ResponseEntity<CallbackResponse> verifySignature(
      String kind, String rawBody, String signature, String signatureAlg, String timestamp, String nonce, String keyId,
      Optional<MerchantCallbackBinding> directBinding) {
    String alg = signatureAlg == null ? "" : signatureAlg.trim().toUpperCase(java.util.Locale.ROOT);
    boolean useRsa2 = "RSA2".equals(alg) || "SHA256WITHRSA".equals(alg) || "RSA-SHA256".equals(alg);
    boolean useHmac = alg.isEmpty() || "HMAC_SHA256".equals(alg) || "HMAC-SHA256".equals(alg);
    if (!useRsa2 && !useHmac) {
      recordCallback(kind, "invalid_signature");
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(CallbackResponse.error("UNSUPPORTED_SIGNATURE_ALG", "Unsupported callback signature algorithm"));
    }
    // Strictly isolate TENANT_DIRECT orders: NEVER fall back to global/platform keys or another tenant's key.
    Optional<String> tenantDirectKey = Optional.empty();
    if (directBinding.isPresent()) {
      tenantDirectKey = tenantDirectKeyResolver.resolveCallbackKey(directBinding.get().credentialRef());
      if (tenantDirectKey.isEmpty()) {
        recordCallback(kind, "not_configured");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(CallbackResponse.error("CALLBACK_VERIFIER_NOT_CONFIGURED",
                "Tenant direct merchant callback verifier is not configured"));
      }
    } else if (useRsa2 ? !publicKeyResolver.isConfigured() : !secretResolver.isConfigured()) {
      recordCallback(kind, "not_configured");
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(CallbackResponse.error("CALLBACK_VERIFIER_NOT_CONFIGURED",
              useRsa2
                  ? "Callback RSA2 verifier public key is not configured"
                  : "Callback HMAC verifier secret is not configured"));
    }
    if (rawBody == null || signature == null || signature.isBlank()) {
      recordCallback(kind, "invalid_signature");
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(CallbackResponse.error("INVALID_SIGNATURE", "Missing callback signature"));
    }
    String tsTrim = timestamp == null ? "" : timestamp.trim();
    String nonceTrim = nonce == null ? "" : nonce.trim();
    if (tsTrim.isEmpty() && (!nonceTrim.isEmpty() || requireTimestamp)) {
      recordCallback(kind, "timestamp_error");
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(CallbackResponse.error("TIMESTAMP_REQUIRED", "Callback timestamp header is required"));
    }
    String signedPayload = rawBody;
    long nowSec = clock.instant().getEpochSecond();
    if (!tsTrim.isEmpty()) {
      if (!tsTrim.matches("[0-9]{1,18}")) {
        recordCallback(kind, "timestamp_error");
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(CallbackResponse.error("TIMESTAMP_EXPIRED", "Invalid callback timestamp"));
      }
      long tsSec = Long.parseLong(tsTrim);
      if (Math.abs(nowSec - tsSec) > toleranceSeconds) {
        recordCallback(kind, "timestamp_error");
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(CallbackResponse.error("TIMESTAMP_EXPIRED", "Callback timestamp outside allowed window"));
      }
      signedPayload = nonceTrim.isEmpty()
          ? tsTrim + "." + rawBody
          : tsTrim + "." + nonceTrim + "." + rawBody;
    }
    boolean matched = false;
    if (tenantDirectKey.isPresent()) {
      if (useRsa2) {
        CallbackPublicKeyResolver directRsa = new CallbackPublicKeyResolver(tenantDirectKey.get(), "", Map.of());
        for (PublicKey candidateKey : directRsa.resolveCandidates(null)) {
          if (CallbackPublicKeyResolver.verifySha256WithRsa(candidateKey, signedPayload, signature)) {
            matched = true;
            break;
          }
        }
      } else {
        byte[] actualBytes = signature.trim().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        String expected = hmacSha256Hex(tenantDirectKey.get(), signedPayload);
        matched = MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actualBytes);
      }
    } else if (useRsa2) {
      for (PublicKey candidateKey : publicKeyResolver.resolveCandidates(keyId)) {
        if (CallbackPublicKeyResolver.verifySha256WithRsa(candidateKey, signedPayload, signature)) {
          matched = true;
          break;
        }
      }
    } else {
      byte[] actualBytes = signature.trim().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8);
      for (String candidateSecret : secretResolver.resolveCandidates(keyId)) {
        String expected = hmacSha256Hex(candidateSecret, signedPayload);
        if (MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actualBytes)) {
          matched = true;
          break;
        }
      }
    }
    if (!matched) {
      recordCallback(kind, "invalid_signature");
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(CallbackResponse.error("INVALID_SIGNATURE", "Callback signature verification failed"));
    }
    if (!nonceTrim.isEmpty()) {
      boolean acquired;
      try {
        acquired = replayGuard.tryAcquire(nonceTrim, Duration.ofSeconds(toleranceSeconds));
      } catch (CallbackReplayStoreException ex) {
        recordCallback(kind, "replay_unavailable");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(CallbackResponse.error("REPLAY_STORE_UNAVAILABLE", "Callback replay guard unavailable"));
      }
      if (!acquired) {
        recordCallback(kind, "replay");
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(CallbackResponse.error("REPLAY_DETECTED", "Duplicate callback nonce"));
      }
    }
    return null;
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

  private static String sha256Hex(String payload) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(payload.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to compute SHA-256", ex);
    }
  }
}
