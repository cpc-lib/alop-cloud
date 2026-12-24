package com.company.alop.reservation.infrastructure.persistence.repository;

import com.company.alop.reservation.domain.repository.ResourceScheduleGuardRepository;
import com.company.alop.reservation.domain.scheduleguard.ResourceScheduleGuard;
import com.company.alop.reservation.infrastructure.persistence.mapper.ReservationMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free optimistic-CAS MyBatis-Plus repository for {@link ResourceScheduleGuard}.
 * Loads and updates guards in ascending {@code resourceUnitId} order without row-level locking reads.
 */
public final class MyBatisResourceScheduleGuardRepository implements ResourceScheduleGuardRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public MyBatisResourceScheduleGuardRepository(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<ResourceScheduleGuard> find(long tenantId, long resourceUnitId) {
    if (tenantId <= 0 || resourceUnitId <= 0) {
      throw new IllegalArgumentException("tenantId and resourceUnitId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Long version = session.getMapper(ReservationMapper.class)
          .queryGuardVersion(tenantId, resourceUnitId);
      return version == null
          ? Optional.empty()
          : Optional.of(new ResourceScheduleGuard(tenantId, resourceUnitId, version));
    }
  }

  @Override
  public List<ResourceScheduleGuard> findAllSorted(long tenantId, Collection<Long> resourceUnitIds) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (resourceUnitIds == null || resourceUnitIds.isEmpty()) {
      return List.of();
    }
    TreeSet<Long> sorted = new TreeSet<>();
    for (Long id : resourceUnitIds) {
      if (id != null && id > 0) {
        sorted.add(id);
      }
    }
    List<ResourceScheduleGuard> result = new ArrayList<>(sorted.size());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ReservationMapper mapper = session.getMapper(ReservationMapper.class);
      for (Long id : sorted) {
        Long version = mapper.queryGuardVersion(tenantId, id);
        if (version != null) {
          result.add(new ResourceScheduleGuard(tenantId, id, version));
        }
      }
    }
    return List.copyOf(result);
  }

  @Override
  public boolean bumpVersionCas(long tenantId, long resourceUnitId, long expectedVersion) {
    if (tenantId <= 0 || resourceUnitId <= 0 || expectedVersion < 0) {
      throw new IllegalArgumentException("guard CAS parameters are invalid");
    }
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      int updated = session.getMapper(ReservationMapper.class)
          .bumpGuardVersionCas(tenantId, resourceUnitId, expectedVersion, now);
      session.commit();
      return updated == 1;
    }
  }
}
