package com.company.alop.iam.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Self-service local credential rotation with password history reuse prevention and maximum
 * password age enforcement (ISSUE-019). Credential failures share the login brute-force guard
 * and return the same generic error as login to avoid account enumeration.
 */
public final class PasswordCredentialService {

  public static final ErrorDefinition PASSWORD_EXPIRED = new ErrorDefinition(
      "PASSWORD_EXPIRED", 403, false, "密码已过期或须强制修改，请修改密码后重新登录");
  public static final ErrorDefinition PASSWORD_REUSED = new ErrorDefinition(
      "PASSWORD_REUSED", 422, false, "新密码不得与当前或最近使用过的密码相同");

  public static final int MAX_HISTORY_DEPTH = 24;

  private final AuthRepository authRepository;
  private final PasswordCredentialRepository credentialRepository;
  private final PasswordEncoder passwordEncoder;
  private final LoginAttemptGuard loginAttemptGuard;
  private final Clock clock;
  private final int historyDepth;
  private final Duration maxAge;
  private final String dummyPasswordHash;

  public PasswordCredentialService(
      AuthRepository authRepository,
      PasswordCredentialRepository credentialRepository,
      PasswordEncoder passwordEncoder,
      LoginAttemptGuard loginAttemptGuard,
      Clock clock,
      int historyDepth,
      Duration maxAge) {
    this.authRepository = Objects.requireNonNull(authRepository, "authRepository must not be null");
    this.credentialRepository = Objects.requireNonNull(credentialRepository, "credentialRepository must not be null");
    this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder must not be null");
    this.loginAttemptGuard = loginAttemptGuard;
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.historyDepth = Math.max(1, Math.min(historyDepth, MAX_HISTORY_DEPTH));
    this.maxAge = (maxAge == null || maxAge.isNegative()) ? Duration.ZERO : maxAge;
    this.dummyPasswordHash = passwordEncoder.encode("alop-dummy-credential-shield-" + UUID.randomUUID());
  }

  public boolean isExpiryEnforced() {
    return !maxAge.isZero();
  }

  /** Returns {@code true} when an administrator forced a change or the password exceeded its max age. */
  public boolean isExpired(long userId) throws SQLException {
    Optional<PasswordCredentialRepository.CredentialState> state = credentialRepository.findState(userId);
    if (state.isPresent() && state.get().mustChange()) {
      return true;
    }
    if (maxAge.isZero()) {
      return false;
    }
    Optional<Instant> changedAt = state.map(PasswordCredentialRepository.CredentialState::passwordChangedAt);
    if (changedAt.isEmpty()) {
      changedAt = credentialRepository.findUserCreatedAt(userId);
    }
    return changedAt.map(at -> !at.plus(maxAge).isAfter(clock.instant())).orElse(false);
  }

  public void changePassword(String account, String currentPassword, String newPassword) throws SQLException {
    if (account == null || account.isBlank() || account.length() > 128
        || currentPassword == null || currentPassword.isEmpty() || currentPassword.length() > PasswordPolicy.MAX_LENGTH
        || newPassword == null || newPassword.isEmpty() || newPassword.length() > PasswordPolicy.MAX_LENGTH) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    String normalizedAccount = account.trim();
    if (loginAttemptGuard != null && loginAttemptGuard.isLocked(normalizedAccount)) {
      throw new BusinessException(AuthService.ACCOUNT_LOCKED);
    }
    Optional<AuthRepository.UserRecord> userOpt = authRepository.findUserByUsername(normalizedAccount);
    if (userOpt.isEmpty()) {
      passwordEncoder.matches(currentPassword, dummyPasswordHash);
      recordFailure(normalizedAccount);
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    AuthRepository.UserRecord user = userOpt.get();
    boolean validCurrent = user.passwordHash() != null
        && user.passwordHash().startsWith("$2")
        && passwordEncoder.matches(currentPassword, user.passwordHash());
    if (!validCurrent || !"ACTIVE".equals(user.status())) {
      recordFailure(normalizedAccount);
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    if (loginAttemptGuard != null) {
      loginAttemptGuard.clearFailures(normalizedAccount);
    }

    PasswordPolicy.validate(user.username(), newPassword);
    if (passwordEncoder.matches(newPassword, user.passwordHash())) {
      throw new BusinessException(PASSWORD_REUSED);
    }
    List<String> history = credentialRepository.findRecentHistoryHashes(user.userId(), historyDepth);
    for (String oldHash : history) {
      if (oldHash != null && oldHash.startsWith("$2") && passwordEncoder.matches(newPassword, oldHash)) {
        throw new BusinessException(PASSWORD_REUSED);
      }
    }

    Instant now = clock.instant();
    String newHash = passwordEncoder.encode(newPassword);
    AuditLogEntry audit = AuditLogEntry.simple(
        0L, user.userId(), "IAM_CREDENTIAL", user.userId(), "PASSWORD_CHANGE",
        null, "{\"historyDepth\":" + historyDepth + "}",
        "self-service password rotation", null, now);
    if (!credentialRepository.rotatePassword(user.userId(), user.passwordHash(), newHash, now, audit)) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
  }

  private void recordFailure(String accountKey) {
    if (loginAttemptGuard != null) {
      loginAttemptGuard.recordFailure(accountKey);
    }
  }
}
