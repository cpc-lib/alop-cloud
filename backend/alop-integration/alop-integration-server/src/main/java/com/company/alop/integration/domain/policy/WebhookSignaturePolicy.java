package com.company.alop.integration.domain.policy;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Fail-closed HMAC-SHA256 webhook signature policy.
 * Never trusts body flags; verifies raw payload bytes in constant time.
 */
public final class WebhookSignaturePolicy {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String SHA256_PREFIX = "sha256=";

    private WebhookSignaturePolicy() {
    }

    public static String signHex(byte[] rawPayload, String secret) {
        if (rawPayload == null) {
            throw new IllegalArgumentException("rawPayload must not be null");
        }
        if (secret == null || secret.isBlank()) {
            throw new BusinessException(IntegrationErrorCodes.WEBHOOK_VERIFIER_NOT_CONFIGURED);
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(rawPayload);
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", ex);
        }
    }

    /**
     * Verifies {@code X-Callback-Signature} against raw payload bytes using constant-time comparison.
     * Fails closed with 503 if the verifier secret is missing/blank, and 403 if the signature is missing or invalid.
     */
    public static void verifyOrThrow(byte[] rawPayload, String secret, String providedSignature) {
        if (secret == null || secret.isBlank()) {
            throw new BusinessException(IntegrationErrorCodes.WEBHOOK_VERIFIER_NOT_CONFIGURED);
        }
        if (rawPayload == null || providedSignature == null || providedSignature.isBlank()) {
            throw new BusinessException(IntegrationErrorCodes.WEBHOOK_SIGNATURE_INVALID);
        }
        String normalized = normalizeSignature(providedSignature);
        if (normalized.isEmpty()) {
            throw new BusinessException(IntegrationErrorCodes.WEBHOOK_SIGNATURE_INVALID);
        }
        String expectedHex = signHex(rawPayload, secret);
        boolean matches = MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.US_ASCII),
                normalized.getBytes(StandardCharsets.US_ASCII));
        if (!matches) {
            throw new BusinessException(IntegrationErrorCodes.WEBHOOK_SIGNATURE_INVALID);
        }
    }

    public static boolean isValid(byte[] rawPayload, String secret, String providedSignature) {
        try {
            verifyOrThrow(rawPayload, secret, providedSignature);
            return true;
        } catch (BusinessException ex) {
            return false;
        }
    }

    private static String normalizeSignature(String headerValue) {
        String trimmed = headerValue.trim().toLowerCase(Locale.ROOT);
        if (trimmed.startsWith(SHA256_PREFIX)) {
            return trimmed.substring(SHA256_PREFIX.length()).trim();
        }
        return trimmed;
    }
}
