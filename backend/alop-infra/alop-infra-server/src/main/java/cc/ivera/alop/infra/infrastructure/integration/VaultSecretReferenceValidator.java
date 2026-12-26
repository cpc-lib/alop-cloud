package cc.ivera.alop.infra.infrastructure.integration;

import cc.ivera.alop.infra.domain.policy.SecretRefValidationPolicy;

/**
 * Infrastructure adapter validating external KMS/Vault secret reference paths
 * before persistence or rotation.
 */
public class VaultSecretReferenceValidator {

    public String validatePath(String rawVaultPath) {
        return SecretRefValidationPolicy.validateAndNormalizeVaultPath(rawVaultPath);
    }

    public String sanitizePreview(String rawPreview) {
        return SecretRefValidationPolicy.sanitizeMaskedPreview(rawPreview);
    }
}
