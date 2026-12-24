package com.company.alop.integration.api.enums;

/** Lifecycle state of external credential metadata (references only, never plaintext secrets). */
public enum CredentialStatus {
    ACTIVE,
    ROTATING,
    EXPIRED,
    REVOKED
}
