package com.company.alop.iam.application.service;

import java.time.Instant;

public record IamSigningKeyRecord(
    String kid,
    String algorithm,
    String publicKeyPem,
    String privateKeyCiphertext,
    String status,
    Instant createdAt,
    Instant activatedAt,
    Instant retiredAt,
    int version
) {
  public static final String STATUS_ACTIVE = "ACTIVE";
  public static final String STATUS_VERIFY_ONLY = "VERIFY_ONLY";
  public static final String STATUS_RETIRED = "RETIRED";
}
