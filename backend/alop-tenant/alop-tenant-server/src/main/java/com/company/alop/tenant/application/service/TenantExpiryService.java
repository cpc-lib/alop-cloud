package com.company.alop.tenant.application.service;

import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.tenant.infrastructure.persistence.mapper.TenantMapper;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free optimistic-CAS batch service transitioning overdue {@code ACTIVE} tenants
 * ({@code expires_at <= now}) to {@code EXPIRED}. Never uses {@code SELECT ... FOR UPDATE}.
 */
public final class TenantExpiryService {

  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public TenantExpiryService(DataSource dataSource, Clock clock) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(TenantMapper.class),
        List.of("mapper/TenantMapper.xml")), clock);
  }

  public TenantExpiryService(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public int expireOverdueTenants(int batchSize) throws SQLException {
    int limit = Math.max(1, Math.min(batchSize, 500));
    Instant now = clock.instant();
    Timestamp nowTs = Timestamp.from(now);
    record Candidate(long id, int version) {}
    List<Candidate> candidates = new ArrayList<>();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows =
          session.getMapper(TenantMapper.class).findOverdueActiveTenants(nowTs, limit);
      for (Map<String, Object> row : rows) {
        candidates.add(new Candidate(
            ((Number) col(row, "id")).longValue(),
            ((Number) col(row, "version")).intValue()));
      }
    }
    int expired = 0;
    for (Candidate candidate : candidates) {
      Integer updated;
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        updated = session.getMapper(TenantMapper.class)
            .expireTenantCas(nowTs, candidate.id(), candidate.version());
      }
      if (updated != null && updated == 1) {
        expired++;
      }
    }
    return expired;
  }

  private static Object col(Map<String, Object> row, String key) {
    if (row.containsKey(key)) {
      return row.get(key);
    }
    return row.get(key.toUpperCase(java.util.Locale.ROOT));
  }
}
