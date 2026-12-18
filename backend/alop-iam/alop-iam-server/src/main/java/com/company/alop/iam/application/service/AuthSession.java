package com.company.alop.iam.application.service;

import java.time.Instant;

public record AuthSession(
    String sessionId,
    long userId,
    long tenantId,
    long membershipId,
    Instant issuedAt,
    Instant expiresAt
) {
}
