package com.company.alop.integration.domain.policy;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import java.util.List;
import java.util.Locale;

/**
 * Enforces that credential metadata stores ONLY external secret references (never plaintext secrets).
 */
public final class CredentialReferencePolicy {

    private static final List<String> ALLOWED_SCHEMES = List.of(
            "vault://",
            "kms://",
            "env://",
            "k8s-secret://",
            "sm://");

    private CredentialReferencePolicy() {
    }

    public static String validate(String reference) {
        if (reference == null || reference.isBlank()) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_CREDENTIAL_REFERENCE);
        }
        String trimmed = reference.trim();
        if (trimmed.contains("\n") || trimmed.contains("\r") || trimmed.contains("BEGIN PRIVATE KEY")) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_CREDENTIAL_REFERENCE);
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        boolean schemeAllowed = false;
        for (String scheme : ALLOWED_SCHEMES) {
            if (lower.startsWith(scheme) && trimmed.length() > scheme.length()) {
                schemeAllowed = true;
                break;
            }
        }
        if (!schemeAllowed) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_CREDENTIAL_REFERENCE);
        }
        return trimmed;
    }

    public static boolean isValid(String reference) {
        try {
            validate(reference);
            return true;
        } catch (BusinessException ex) {
            return false;
        }
    }
}
