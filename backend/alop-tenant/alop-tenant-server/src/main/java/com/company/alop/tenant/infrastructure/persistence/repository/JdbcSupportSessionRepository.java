package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.tenant.infrastructure.persistence.entity.SupportSessionEntity;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free MyBatis-Plus + XML repository for the frozen {@code alop_tenant.support_session} table.
 * Never uses SELECT ... FOR UPDATE; revocation uses conditional CAS on status='ACTIVE'.
 */
public class JdbcSupportSessionRepository {

  public record SupportSessionRecord(
      long id, long platformUserId, long tenantId, String reason,
      String permissionsJson, Instant startTime, Instant expireTime, String status, Instant createdAt) {}

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;

  public JdbcSupportSessionRepository(DataSource dataSource, LongSupplier idGenerator) {
    this(TenantMapperSupport.factoryFrom(dataSource), idGenerator);
  }

  public JdbcSupportSessionRepository(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator) {
    this.sqlSessionFactory =
        Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public SupportSessionRecord create(
      long platformUserId, long tenantId, String reason, String permissionsJson,
      Instant startTime, Instant expireTime) throws SQLException {
    long id = idGenerator.getAsLong();
    String perms = (permissionsJson == null || permissionsJson.isBlank()) ? "[]" : permissionsJson;
    TenantMapperSupport.inAutoCommitSession(sqlSessionFactory, mapper -> {
      mapper.insertSupportSession(id, platformUserId, tenantId, reason, perms,
          Timestamp.from(startTime), Timestamp.from(expireTime), Timestamp.from(startTime));
      return null;
    });
    return new SupportSessionRecord(
        id, platformUserId, tenantId, reason, perms, startTime, expireTime, "ACTIVE", startTime);
  }

  public Optional<SupportSessionRecord> findById(long id) throws SQLException {
    SupportSessionEntity row = TenantMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findSupportSessionById(id));
    if (row == null) {
      return Optional.empty();
    }
    return Optional.of(new SupportSessionRecord(
        row.getId(), row.getPlatformUserId(), row.getTenantId(),
        row.getReason(), row.getPermissionsJson(),
        row.getStartTime().toInstant(), row.getExpireTime().toInstant(),
        row.getStatus(), row.getCreatedAt().toInstant()));
  }

  public boolean revoke(long id) throws SQLException {
    int updated = TenantMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.revokeSupportSession(id));
    return updated == 1;
  }
}
