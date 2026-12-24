package com.company.alop.iam.domain.auth;

import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import com.company.alop.iam.domain.model.UserId;
import java.time.Instant;
import java.util.Objects;

/** Single-use, time-bounded MFA verification challenge. */
public final class MfaChallenge {
  private final String challengeId;
  private final UserId userId;
  private final Instant expiresAt;
  private boolean consumed;

  public MfaChallenge(String challengeId, UserId userId, Instant expiresAt, boolean consumed) {
    if (challengeId == null || challengeId.isBlank()) {
      throw new IllegalArgumentException("challengeId is required");
    }
    this.challengeId = challengeId.trim();
    this.userId = Objects.requireNonNull(userId, "userId must not be null");
    this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    this.consumed = consumed;
  }

  public boolean isExpired(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    return !expiresAt.isAfter(now);
  }

  public void consume(Instant now) {
    if (consumed) {
      throw new IamDomainException(
          IamErrorCodes.CHALLENGE_ALREADY_CONSUMED, 409, "MFA challenge already consumed");
    }
    if (isExpired(now)) {
      throw new IamDomainException(
          IamErrorCodes.CHALLENGE_EXPIRED, 401, "MFA challenge has expired");
    }
    this.consumed = true;
  }

  public String challengeId() {
    return challengeId;
  }

  public UserId userId() {
    return userId;
  }

  public Instant expiresAt() {
    return expiresAt;
  }

  public boolean isConsumed() {
    return consumed;
  }
}
