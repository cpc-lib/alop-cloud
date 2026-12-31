package cc.ivera.alop.invoice.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.security.CallbackReplayGuard;
import cc.ivera.alop.framework.security.CallbackReplayGuard.CallbackReplayStoreException;
import cc.ivera.alop.framework.security.CallbackSecretResolver;
import cc.ivera.alop.framework.security.InMemoryCallbackReplayGuard;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoCallbackKeyResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Multi-tenant Nuonuo e-invoice callback endpoint ({@code /api/callback/v1/invoices/nuonuo}).
 *
 * <p>Mirrors {@code PaymentCallbackV1Controller} security invariants:
 * <ol>
 *   <li>Read-only lookup of bound {@code (tenantId, authMode, salerTaxNum, callbackSecretRef)} by unique {@code orderNo}.</li>
 *   <li>Never trusts payload {@code tenantId} or {@code signatureValid}.</li>
 *   <li>{@code TENANT_DIRECT} orders strictly verify using ONLY that tenant's {@code callbackSecretRef} (no platform fallback).</li>
 *   <li>Supports {@code X-Callback-Timestamp} window checks and {@code X-Callback-Nonce} distributed replay protection.</li>
 *   <li>Fail-closed {@code 503 CALLBACK_VERIFIER_NOT_CONFIGURED} when secret ref is unresolved; {@code 403} on signature/timestamp/replay/taxNum mismatch.</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/callback/v1/invoices")
public class InvoiceCallbackV1Controller {

  public static final String SIGNATURE_HEADER = "X-Callback-Signature";
  public static final String TIMESTAMP_HEADER = "X-Callback-Timestamp";
  public static final String NONCE_HEADER = "X-Callback-Nonce";
  public static final String KEY_ID_HEADER = "X-Callback-Key-Id";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  public record InvoiceCallbackBinding(
      long tenantId,
      String authMode,
      String expectedSalerTaxNum,
      String callbackSecretRef) {
    public boolean isTenantDirect() {
      return "TENANT_DIRECT".equalsIgnoreCase(authMode);
    }
  }

  @FunctionalInterface
  public interface BindingLookup {
    Optional<InvoiceCallbackBinding> findByOrderNo(String orderNo);
  }

  public record CallbackResult(String code, String message, Long tenantId, String status) {
    public CallbackResult(String code, String message) {
      this(code, message, null, null);
    }

    public static CallbackResult accepted() {
      return new CallbackResult("200", "accepted", null, null);
    }
  }

  @FunctionalInterface
  public interface CallbackHandler {
    CallbackResult onVerifiedCallback(InvoiceCallbackBinding binding, JsonNode payload);
  }

  private final BindingLookup bindingLookup;
  private final NuonuoCallbackKeyResolver keyResolver;
  private final CallbackSecretResolver platformSecretResolver;
  private final CallbackHandler handler;
  private final boolean requireTimestamp;
  private final long toleranceSeconds;
  private final Clock clock;
  private final CallbackReplayGuard replayGuard;

  @Autowired
  public InvoiceCallbackV1Controller(
      ObjectProvider<InvoiceService> invoiceServiceProvider,
      ObjectProvider<NuonuoCallbackKeyResolver> keyResolverProvider,
      ObjectProvider<CallbackSecretResolver> platformSecretResolverProvider,
      ObjectProvider<CallbackReplayGuard> replayGuardProvider,
      @Value("${alop.invoice.nuonuo.callback-secret:}") String platformCallbackSecret,
      @Value("${alop.invoice.callback.require-timestamp:false}") boolean requireTimestamp,
      @Value("${alop.invoice.callback.tolerance-seconds:300}") long toleranceSeconds) {
    InvoiceService svc = invoiceServiceProvider.getIfAvailable();
    this.bindingLookup = svc != null ? svc::lookupNuonuoCallbackBinding : orderNo -> Optional.empty();
    NuonuoCallbackKeyResolver resolver = keyResolverProvider.getIfAvailable();
    this.keyResolver = resolver != null ? resolver : NuonuoCallbackKeyResolver.noop();
    CallbackSecretResolver platformResolver = platformSecretResolverProvider.getIfAvailable();
    this.platformSecretResolver = platformResolver != null
        ? platformResolver
        : new CallbackSecretResolver(platformCallbackSecret);
    this.handler = svc != null ? svc::handleVerifiedNuonuoCallback : (binding, payload) -> CallbackResult.accepted();
    this.requireTimestamp = requireTimestamp;
    this.toleranceSeconds = Math.max(1L, toleranceSeconds);
    this.clock = Clock.systemUTC();
    CallbackReplayGuard guard = replayGuardProvider.getIfAvailable();
    this.replayGuard = guard != null ? guard : new InMemoryCallbackReplayGuard();
  }

  public InvoiceCallbackV1Controller(
      BindingLookup bindingLookup,
      NuonuoCallbackKeyResolver keyResolver,
      String platformCallbackSecret,
      CallbackHandler handler) {
    this(
        bindingLookup,
        keyResolver,
        new CallbackSecretResolver(platformCallbackSecret),
        handler,
        false,
        300L,
        Clock.systemUTC(),
        new InMemoryCallbackReplayGuard());
  }

  public InvoiceCallbackV1Controller(
      BindingLookup bindingLookup,
      NuonuoCallbackKeyResolver keyResolver,
      CallbackSecretResolver platformSecretResolver,
      CallbackHandler handler,
      boolean requireTimestamp,
      long toleranceSeconds,
      Clock clock,
      CallbackReplayGuard replayGuard) {
    this.bindingLookup = Objects.requireNonNull(bindingLookup, "bindingLookup must not be null");
    this.keyResolver = Objects.requireNonNull(keyResolver, "keyResolver must not be null");
    this.platformSecretResolver = Objects.requireNonNull(platformSecretResolver, "platformSecretResolver must not be null");
    this.handler = Objects.requireNonNull(handler, "handler must not be null");
    this.requireTimestamp = requireTimestamp;
    this.toleranceSeconds = Math.max(1L, toleranceSeconds);
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.replayGuard = Objects.requireNonNull(replayGuard, "replayGuard must not be null");
  }

  @PostMapping("/nuonuo")
  public ResponseEntity<CallbackResult> nuonuoCallback(
      @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
      @RequestHeader(value = TIMESTAMP_HEADER, required = false) String timestamp,
      @RequestHeader(value = NONCE_HEADER, required = false) String nonce,
      @RequestHeader(value = KEY_ID_HEADER, required = false) String keyId,
      @RequestBody String rawBody) {
    if (rawBody == null || rawBody.isBlank()) {
      return ResponseEntity.badRequest()
          .body(new CallbackResult("INVALID_PAYLOAD", "Empty callback body"));
    }
    JsonNode root;
    try {
      root = MAPPER.readTree(rawBody);
    } catch (Exception ex) {
      return ResponseEntity.badRequest()
          .body(new CallbackResult("INVALID_PAYLOAD", "Malformed callback JSON"));
    }
    String orderNo = root.path("orderNo").asText("").trim();
    if (orderNo.isEmpty()) {
      return ResponseEntity.badRequest()
          .body(new CallbackResult("INVALID_PAYLOAD", "Missing orderNo"));
    }

    Optional<InvoiceCallbackBinding> bindingOpt = bindingLookup.findByOrderNo(orderNo);
    List<String> candidateSecrets;
    if (bindingOpt.isPresent() && bindingOpt.get().isTenantDirect()) {
      // Strictly isolate TENANT_DIRECT orders: NEVER fall back to platform secret or another tenant.
      Optional<String> tenantSecret = keyResolver.resolveSecret(bindingOpt.get().callbackSecretRef());
      if (tenantSecret.isEmpty()) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(new CallbackResult(
                "CALLBACK_VERIFIER_NOT_CONFIGURED",
                "Tenant direct invoice callback verifier is not configured"));
      }
      candidateSecrets = List.of(tenantSecret.get());
    } else {
      if (!platformSecretResolver.isConfigured()) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(new CallbackResult(
                "CALLBACK_VERIFIER_NOT_CONFIGURED",
                "Invoice callback verifier secret is not configured"));
      }
      candidateSecrets = platformSecretResolver.resolveCandidates(keyId);
    }

    if (signature == null || signature.isBlank()) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(new CallbackResult("INVALID_SIGNATURE", "Missing callback signature"));
    }

    String tsTrim = timestamp == null ? "" : timestamp.trim();
    String nonceTrim = nonce == null ? "" : nonce.trim();
    if (tsTrim.isEmpty() && (!nonceTrim.isEmpty() || requireTimestamp)) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(new CallbackResult("TIMESTAMP_REQUIRED", "Callback timestamp header is required"));
    }

    String signedPayload = rawBody;
    if (!tsTrim.isEmpty()) {
      if (!tsTrim.matches("[0-9]{1,18}")) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(new CallbackResult("TIMESTAMP_EXPIRED", "Invalid callback timestamp"));
      }
      long tsSec = Long.parseLong(tsTrim);
      long nowSec = clock.instant().getEpochSecond();
      if (Math.abs(nowSec - tsSec) > toleranceSeconds) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(new CallbackResult("TIMESTAMP_EXPIRED", "Callback timestamp outside allowed window"));
      }
      signedPayload = nonceTrim.isEmpty()
          ? tsTrim + "." + rawBody
          : tsTrim + "." + nonceTrim + "." + rawBody;
    }

    byte[] actualBytes = signature.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
    boolean matched = false;
    for (String candidateSecret : candidateSecrets) {
      String expectedSig = hmacSha256Hex(candidateSecret, signedPayload);
      if (MessageDigest.isEqual(expectedSig.getBytes(StandardCharsets.UTF_8), actualBytes)) {
        matched = true;
        break;
      }
    }
    if (!matched) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(new CallbackResult("INVALID_SIGNATURE", "Callback signature verification failed"));
    }

    if (bindingOpt.isEmpty()) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND)
          .body(new CallbackResult("INVOICE_ORDER_NOT_FOUND", "Invoice order binding not found"));
    }

    InvoiceCallbackBinding binding = bindingOpt.get();
    String callbackTaxNum = root.path("salerTaxNum").asText("").trim().toUpperCase(Locale.ROOT);
    if (binding.expectedSalerTaxNum() != null && !binding.expectedSalerTaxNum().isBlank()
        && !callbackTaxNum.equals(binding.expectedSalerTaxNum().trim().toUpperCase(Locale.ROOT))) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(new CallbackResult("TAX_NUM_MISMATCH", "Callback salerTaxNum does not match bound tenant"));
    }

    if (!nonceTrim.isEmpty()) {
      boolean acquired;
      try {
        acquired = replayGuard.tryAcquire(nonceTrim, Duration.ofSeconds(toleranceSeconds));
      } catch (CallbackReplayStoreException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(new CallbackResult("REPLAY_STORE_UNAVAILABLE", "Callback replay guard unavailable"));
      }
      if (!acquired) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(new CallbackResult("REPLAY_DETECTED", "Duplicate callback nonce"));
      }
    }

    try {
      CallbackResult result = handler.onVerifiedCallback(binding, root);
      return ResponseEntity.ok(result);
    } catch (BusinessException ex) {
      int status = ex.error().httpStatus();
      if (status >= 500) {
        releaseNonceQuietly(nonceTrim);
      }
      return ResponseEntity.status(status)
          .body(new CallbackResult(ex.error().code(), ex.getMessage()));
    } catch (RuntimeException ex) {
      releaseNonceQuietly(nonceTrim);
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(new CallbackResult("INVOICE_CALLBACK_UNAVAILABLE", "Invoice callback processing error"));
    }
  }

  public ResponseEntity<CallbackResult> nuonuoCallback(String signature, String rawBody) {
    return nuonuoCallback(signature, null, null, null, rawBody);
  }

  private void releaseNonceQuietly(String nonceTrim) {
    if (!nonceTrim.isEmpty()) {
      try {
        replayGuard.release(nonceTrim);
      } catch (RuntimeException ignored) {
        // Best-effort release so transient store error never masks the 503 response.
      }
    }
  }

  public static String hmacSha256Hex(String secret, String payload) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to compute HMAC-SHA256", ex);
    }
  }
}
