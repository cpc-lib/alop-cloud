package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.iam.application.service.PasswordCredentialRepository;
import com.company.alop.iam.infrastructure.persistence.entity.CredentialStateEntity;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free MyBatis-Plus + XML credential repository. Serializes concurrent rotations purely
 * through the conditional CAS {@code UPDATE platform_user ... WHERE password_hash = ?} (never row
 * locks via explicit locking reads).
 */
public final class JdbcPasswordCredentialRepository implements PasswordCredentialRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final JdbcAuditLogWriter auditLogWriter;

  public JdbcPasswordCredentialRepository(
      DataSource dataSource, LongSupplier idGenerator, JdbcAuditLogWriter auditLogWriter) {
    this(IamMapperSupport.factoryFrom(dataSource), idGenerator, auditLogWriter);
  }

  public JdbcPasswordCredentialRepository(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, JdbcAuditLogWriter auditLogWriter) {
    this.sqlSessionFactory =
        Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.auditLogWriter = auditLogWriter;
  }

  @Override
  public Optional<CredentialState> findState(long userId) throws SQLException {
    CredentialStateEntity row = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findCredentialState(userId));
    if (row == null) {
      return Optional.empty();
    }
    Instant changedAt = row.getPasswordChangedAt() == null
        ? null : row.getPasswordChangedAt().toInstant();
    return Optional.of(new CredentialState(changedAt, Integer.valueOf(1).equals(row.getMustChange())));
  }

  @Override
  public Optional<Instant> findUserCreatedAt(long userId) throws SQLException {
    Timestamp ts = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findPlatformUserCreatedAt(userId));
    return Optional.ofNullable(ts).map(Timestamp::toInstant);
  }

  @Override
  public List<String> findRecentHistoryHashes(long userId, int limit) throws SQLException {
    int bounded = Math.max(1, Math.min(limit, 24));
    return IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findRecentPasswordHistoryHashes(userId, bounded));
  }

  @Override
  public boolean rotatePassword(
      long userId, String expectedOldHash, String newHash, Instant now, AuditLogEntry audit) throws SQLException {
    Objects.requireNonNull(expectedOldHash, "expectedOldHash must not be null");
    Objects.requireNonNull(newHash, "newHash must not be null");
    Objects.requireNonNull(now, "now must not be null");
    Timestamp ts = Timestamp.from(now);
    return IamMapperSupport.inTransaction(sqlSessionFactory, (session, mapper) -> {
      int updated = mapper.updatePlatformUserPasswordHash(userId, newHash, expectedOldHash);
      if (updated != 1) {
        session.rollback();
        return false;
      }
      mapper.insertPasswordHistory(idGenerator.getAsLong(), userId, expectedOldHash, ts);
      int stateUpdated = mapper.updateCredentialStatePasswordChanged(userId, ts);
      if (stateUpdated == 0) {
        mapper.insertCredentialState(userId, ts);
      }
      if (audit != null && auditLogWriter != null) {
        appendAudit(session, audit);
      }
      return true;
    });
  }

  private void appendAudit(SqlSession session, AuditLogEntry audit) throws SQLException {
    try {
      auditLogWriter.append(session.getConnection(), audit);
    } catch (RuntimeException failure) {
      SQLException sqlFailure = IamMapperSupport.findSqlException(failure);
      if (sqlFailure != null) {
        throw sqlFailure;
      }
      throw failure;
    }
  }
}
