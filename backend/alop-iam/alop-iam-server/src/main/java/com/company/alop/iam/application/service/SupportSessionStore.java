package com.company.alop.iam.application.service;

import java.time.Instant;

/** Durable backing store for time-boxed platform support sessions (persisted in {@code alop_tenant}). */
public interface SupportSessionStore {

  record StoredSupportSession(
      String sessionId, long tenantId, long staffUserId, String status,
      String reason, String scope, Instant expiresAt, Instant createdAt) {}

  StoredSupportSession create(long staffUserId, long tenantId, String reason, String scope, Instant expiresAt);

  boolean revoke(String sessionId);
}
