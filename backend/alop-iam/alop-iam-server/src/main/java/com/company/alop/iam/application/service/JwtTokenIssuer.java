package com.company.alop.iam.application.service;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;

/**
 * Signs tenant-scoped RS256 JWTs using the current ACTIVE DB-encrypted RSA signing key.
 */
public class JwtTokenIssuer {

  private final IamSigningKeyService signingKeyService;
  private final String issuer;
  private final String audience;
  private final Clock clock;

  public JwtTokenIssuer(IamSigningKeyService signingKeyService, String issuer, String audience, Clock clock) {
    this.signingKeyService = Objects.requireNonNull(signingKeyService, "signingKeyService must not be null");
    if (issuer == null || issuer.isBlank()) {
      throw new IllegalArgumentException("issuer is required");
    }
    if (audience == null || audience.isBlank()) {
      throw new IllegalArgumentException("audience is required");
    }
    this.issuer = issuer;
    this.audience = audience;
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record IssuedToken(String token, String sessionId, Instant issuedAt, Instant expiresAt, long expiresInSeconds) {
  }

  public IssuedToken issue(long userId, long tenantId, long membershipId, String sessionId, Duration ttl)
      throws SQLException {
    return issue(userId, tenantId, membershipId, sessionId, ttl, java.util.List.of(), null, null);
  }

  public IssuedToken issue(
      long userId,
      long tenantId,
      long membershipId,
      String sessionId,
      Duration ttl,
      java.util.Collection<String> permissions,
      String dataScope,
      Long orgId)
      throws SQLException {
    IamSigningKeyService.ActiveSigningKey activeKey = signingKeyService.loadActiveSigningKey();
    Instant now = clock.instant();
    Instant exp = now.plus(ttl);
    JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
        .issuer(issuer)
        .audience(audience)
        .subject(Long.toString(userId))
        .jwtID(sessionId)
        .issueTime(Date.from(now))
        .expirationTime(Date.from(exp))
        .claim("tenantId", tenantId)
        .claim("membershipId", membershipId);
    if (permissions != null && !permissions.isEmpty()) {
      builder.claim("permissions", java.util.List.copyOf(permissions));
    }
    if (dataScope != null && !dataScope.isBlank()) {
      builder.claim("dataScope", dataScope.trim());
    }
    if (orgId != null && orgId > 0) {
      builder.claim("orgId", orgId);
    }
    JWTClaimsSet claims = builder.build();
    JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
        .keyID(activeKey.kid())
        .build();
    SignedJWT signed = new SignedJWT(header, claims);
    try {
      signed.sign(new RSASSASigner(activeKey.privateKey()));
    } catch (JOSEException ex) {
      throw new IllegalStateException("Failed to sign RS256 access token", ex);
    }
    return new IssuedToken(signed.serialize(), sessionId, now, exp, ttl.toSeconds());
  }
}
