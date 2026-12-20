package com.company.alop.iam.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port for local credential history and password-age state. */
public interface PasswordCredentialRepository {

  record CredentialState(Instant passwordChangedAt, boolean mustChange) {
  }

  Optional<CredentialState> findState(long userId) throws SQLException;

  Optional<Instant> findUserCreatedAt(long userId) throws SQLException;

  /** Returns up to {@code limit} most recent historical password hashes (newest first). */
  List<String> findRecentHistoryHashes(long userId, int limit) throws SQLException;

  /**
   * Atomically CAS-rotates {@code platform_user.password_hash} from {@code expectedOldHash} to
   * {@code newHash}, appends the old hash to history, upserts credential state, and appends the
   * optional audit entry in the same local transaction. Returns {@code false} on CAS conflict.
   */
  boolean rotatePassword(long userId, String expectedOldHash, String newHash, Instant now, AuditLogEntry audit)
      throws SQLException;
}
