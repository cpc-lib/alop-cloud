package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.iam.application.service.ExternalIdentityBindingResolver;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Persistent MyBatis-Plus + XML binding store for {@code user_external_identity}
 * ({@code provider, app_id, open_id -> user_id}). Strictly matches active bindings by
 * {@code (provider, app_id, open_id)} to prevent cross-app collisions. Never uses pessimistic
 * locks; rebind/unbind use optimistic CAS on {@code version}.
 */
public class JdbcExternalIdentityBindingResolver implements ExternalIdentityBindingResolver {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public JdbcExternalIdentityBindingResolver(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(IamMapperSupport.factoryFrom(dataSource), idGenerator, clock);
  }

  public JdbcExternalIdentityBindingResolver(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory =
        Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<Long> findBoundUserId(String provider, String appId, String openId, String unionId) {
    if (isBlank(provider) || isBlank(appId) || isBlank(openId)) {
      return Optional.empty();
    }
    try {
      Long uid = IamMapperSupport.inAutoCommitSession(sqlSessionFactory, mapper ->
          mapper.findBoundExternalIdentityUserId(
              provider.trim().toUpperCase(), appId.trim(), openId.trim()));
      return uid != null && uid > 0 ? Optional.of(uid) : Optional.empty();
    } catch (SQLException ex) {
      return Optional.empty();
    }
  }

  public long bindIdentity(String provider, String appId, String openId, String unionId, long userId)
      throws SQLException {
    if (isBlank(provider) || isBlank(appId) || isBlank(openId) || userId <= 0) {
      throw new IllegalArgumentException("provider, appId, openId, and positive userId are required");
    }
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    Timestamp nowTs = Timestamp.from(now);
    IamMapperSupport.inAutoCommitSession(sqlSessionFactory, mapper -> {
      mapper.insertExternalIdentity(id, provider.trim().toUpperCase(), appId.trim(), openId.trim(),
          isBlank(unionId) ? null : unionId.trim(), userId, nowTs);
      return null;
    });
    return id;
  }

  public boolean revokeBinding(String provider, String appId, String openId, long userId, int expectedVersion)
      throws SQLException {
    if (isBlank(provider) || isBlank(appId) || isBlank(openId) || userId <= 0) {
      return false;
    }
    int updated = IamMapperSupport.inAutoCommitSession(sqlSessionFactory, mapper ->
        mapper.revokeExternalIdentity(provider.trim().toUpperCase(), appId.trim(), openId.trim(),
            userId, expectedVersion, Timestamp.from(clock.instant())));
    return updated == 1;
  }

  private static boolean isBlank(String val) {
    return val == null || val.isBlank();
  }
}
