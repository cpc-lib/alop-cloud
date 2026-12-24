package com.company.alop.infra.domain.policy;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.domain.model.InfraErrors;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Pure domain policy ensuring secret references store only opaque KMS/Vault URIs
 * and never plaintext secrets, tokens, or private key material.
 */
public final class SecretRefValidationPolicy {

    private static final List<String> ALLOWED_SCHEMES = List.of("vault://", "kms://");
    private static final Pattern CONTROL_OR_SPACE = Pattern.compile("[\\s\\p{Cntrl}]");
    private static final List<String> PLAINTEXT_MARKERS = List.of(
            "BEGIN PRIVATE KEY",
            "BEGIN RSA PRIVATE KEY",
            "BEGIN EC PRIVATE KEY",
            "-----BEGIN",
            "sk_live_",
            "sk_test_",
            "AKIA",
            "password=",
            "secret=");

    private SecretRefValidationPolicy() {
    }

    public static String validateAndNormalizeVaultPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new BusinessException(InfraErrors.SECRET_REF_PLAINTEXT_REJECTED);
        }
        String trimmed = rawPath.trim();
        if (CONTROL_OR_SPACE.matcher(trimmed).find()) {
            throw new BusinessException(InfraErrors.SECRET_REF_PLAINTEXT_REJECTED);
        }
        for (String marker : PLAINTEXT_MARKERS) {
            if (trimmed.contains(marker)) {
                throw new BusinessException(InfraErrors.SECRET_REF_PLAINTEXT_REJECTED);
            }
        }
        boolean allowed = false;
        for (String scheme : ALLOWED_SCHEMES) {
            if (trimmed.startsWith(scheme) && trimmed.length() > scheme.length()) {
                allowed = true;
                break;
            }
        }
        if (!allowed) {
            throw new BusinessException(InfraErrors.SECRET_REF_PLAINTEXT_REJECTED);
        }
        return trimmed;
    }

    public static String sanitizeMaskedPreview(String rawPreview) {
        if (rawPreview == null || rawPreview.isBlank()) {
            return "****";
        }
        String trimmed = rawPreview.trim();
        if (trimmed.length() > 32) {
            throw new BusinessException(InfraErrors.SECRET_REF_PLAINTEXT_REJECTED);
        }
        for (String marker : PLAINTEXT_MARKERS) {
            if (trimmed.contains(marker)) {
                throw new BusinessException(InfraErrors.SECRET_REF_PLAINTEXT_REJECTED);
            }
        }
        return trimmed;
    }
}
