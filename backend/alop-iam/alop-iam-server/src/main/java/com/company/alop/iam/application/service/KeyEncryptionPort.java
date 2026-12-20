package com.company.alop.iam.application.service;

/**
 * Pluggable key-encryption SPI decoupling {@link IamSigningKeyService} from local AES-256-GCM
 * so production deployments can swap in KMS/HSM envelope encryption without touching key rotation logic.
 */
public interface KeyEncryptionPort {

  String encrypt(byte[] privateKeyPkcs8, String kid, String algorithm);

  byte[] decrypt(String encodedCiphertext, String kid, String algorithm);

  default String providerId() {
    return "custom";
  }
}
