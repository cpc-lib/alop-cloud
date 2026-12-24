package com.company.alop.infra.api.enums;

/** Lifecycle state of an opaque secret reference (never plaintext secret material). */
public enum SecretRefStatus {
    ACTIVE,
    ROTATING,
    REVOKED
}
