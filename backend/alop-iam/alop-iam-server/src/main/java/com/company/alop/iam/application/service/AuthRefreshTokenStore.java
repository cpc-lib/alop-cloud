package com.company.alop.iam.application.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

/**
 * Port for single-use rotating refresh token persistence. Implementations must store only
 * the SHA-256 token hash and perform {@link #consume(String)} atomically.
 */
public interface AuthRefreshTokenStore {

  record RefreshSession(long userId, long tenantId, long membershipId, Instant issuedAt, Instant expiresAt) {
  }

  void save(String tokenHash, RefreshSession session, Duration ttl);

  Optional<RefreshSession> consume(String tokenHash);

  void revoke(String tokenHash);

  static String hashToken(String rawToken) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(rawToken.trim().getBytes(StandardCharsets.UTF_8)));
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to hash refresh token", ex);
    }
  }

  static String normalizeAccountKey(String account) {
    String clean = account == null ? "" : account.trim().toLowerCase(Locale.ROOT);
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(clean.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to hash account key", ex);
    }
  }
}
