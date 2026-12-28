package cc.ivera.alop.invoice.interfaces.rest;

import cc.ivera.alop.invoice.application.service.InvoiceService;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoCallbackKeyResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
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
 *   <li>Fail-closed {@code 503 CALLBACK_VERIFIER_NOT_CONFIGURED} when secret ref is unresolved; {@code 403} on signature/taxNum mismatch.</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/callback/v1/invoices")
public class InvoiceCallbackV1Controller {

  public static final String SIGNATURE_HEADER = "X-Callback-Signature";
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
  private final String platformCallbackSecret;
  private final CallbackHandler handler;

  @Autowired
  public InvoiceCallbackV1Controller(
      ObjectProvider<InvoiceService> invoiceServiceProvider,
      ObjectProvider<NuonuoCallbackKeyResolver> keyResolverProvider,
      @Value("${alop.invoice.nuonuo.callback-secret:}") String platformCallbackSecret) {
    InvoiceService svc = invoiceServiceProvider.getIfAvailable();
    this.bindingLookup = svc != null ? svc::lookupNuonuoCallbackBinding : orderNo -> Optional.empty();
    NuonuoCallbackKeyResolver resolver = keyResolverProvider.getIfAvailable();
    this.keyResolver = resolver != null ? resolver : NuonuoCallbackKeyResolver.noop();
    this.platformCallbackSecret = platformCallbackSecret == null ? "" : platformCallbackSecret.trim();
    this.handler = svc != null ? svc::handleVerifiedNuonuoCallback : (binding, payload) -> CallbackResult.accepted();
  }

  public InvoiceCallbackV1Controller(
      BindingLookup bindingLookup,
      NuonuoCallbackKeyResolver keyResolver,
      String platformCallbackSecret,
      CallbackHandler handler) {
    this.bindingLookup = Objects.requireNonNull(bindingLookup, "bindingLookup must not be null");
    this.keyResolver = Objects.requireNonNull(keyResolver, "keyResolver must not be null");
    this.platformCallbackSecret = platformCallbackSecret == null ? "" : platformCallbackSecret.trim();
    this.handler = Objects.requireNonNull(handler, "handler must not be null");
  }

  @PostMapping("/nuonuo")
  public ResponseEntity<CallbackResult> nuonuoCallback(
      @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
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
    String secretToUse;
    if (bindingOpt.isPresent() && bindingOpt.get().isTenantDirect()) {
      // Strictly isolate TENANT_DIRECT orders: NEVER fall back to platform secret or another tenant.
      Optional<String> tenantSecret = keyResolver.resolveSecret(bindingOpt.get().callbackSecretRef());
      if (tenantSecret.isEmpty()) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(new CallbackResult(
                "CALLBACK_VERIFIER_NOT_CONFIGURED",
                "Tenant direct invoice callback verifier is not configured"));
      }
      secretToUse = tenantSecret.get();
    } else {
      if (platformCallbackSecret.isBlank()) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(new CallbackResult(
                "CALLBACK_VERIFIER_NOT_CONFIGURED",
                "Invoice callback verifier secret is not configured"));
      }
      secretToUse = platformCallbackSecret;
    }

    if (signature == null || signature.isBlank()) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(new CallbackResult("INVALID_SIGNATURE", "Missing callback signature"));
    }
    String expectedSig = hmacSha256Hex(secretToUse, rawBody);
    byte[] actualBytes = signature.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
    if (!MessageDigest.isEqual(expectedSig.getBytes(StandardCharsets.UTF_8), actualBytes)) {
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

    CallbackResult result = handler.onVerifiedCallback(binding, root);
    return ResponseEntity.ok(result);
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
