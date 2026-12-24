package com.company.alop.ap.infrastructure.persistence.repository;

import com.company.alop.ap.api.enums.PayoutStatus;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.payout.PayoutOrder;
import com.company.alop.ap.domain.repository.PayoutOrderRepository;
import com.company.alop.ap.infrastructure.persistence.mapper.ApDomainMapper;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus XML backed, tenant-isolated optimistic-CAS {@link PayoutOrderRepository}.
 * Because {@link PayoutOrder} does not carry {@code tenantId}, callers using the 2-arg
 * {@link #save(PayoutOrder, int)} should construct this repository bound to a tenant,
 * or invoke {@link #save(long, PayoutOrder, int)} explicitly.
 */
public class MyBatisPayoutOrderRepository implements PayoutOrderRepository {
  private final SqlSessionFactory sqlSessionFactory;
  private final Long boundTenantId;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public MyBatisPayoutOrderRepository(SqlSessionFactory sqlSessionFactory) {
    this(sqlSessionFactory, null, new SnowflakeIdGenerator(15L)::nextId, Clock.systemUTC());
  }

  public MyBatisPayoutOrderRepository(SqlSessionFactory sqlSessionFactory, long boundTenantId) {
    this(sqlSessionFactory, boundTenantId, new SnowflakeIdGenerator(15L)::nextId, Clock.systemUTC());
    if (boundTenantId <= 0) {
      throw new IllegalArgumentException("boundTenantId must be positive");
    }
  }

  public MyBatisPayoutOrderRepository(
      SqlSessionFactory sqlSessionFactory,
      Long boundTenantId,
      LongSupplier idGenerator,
      Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.boundTenantId = boundTenantId;
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<PayoutOrder> findByRequestId(long tenantId, long requestId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(ApDomainMapper.class)
          .findPayoutOrderByRequestId(tenantId, requestId);
      return row == null ? Optional.empty() : Optional.of(toDomain(row));
    }
  }

  @Override
  public Optional<PayoutOrder> findByProviderRequestNo(long tenantId, String providerRequestNo) {
    if (providerRequestNo == null || providerRequestNo.isBlank()) {
      return Optional.empty();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(ApDomainMapper.class)
          .findPayoutOrderByProviderRequestNo(tenantId, providerRequestNo.trim());
      return row == null ? Optional.empty() : Optional.of(toDomain(row));
    }
  }

  @Override
  public boolean save(PayoutOrder payoutOrder, int expectedVersion) {
    if (boundTenantId == null) {
      throw new UnsupportedOperationException(
          "tenantId is required; construct with boundTenantId or use save(tenantId, payoutOrder, expectedVersion)");
    }
    return save(boundTenantId, payoutOrder, expectedVersion);
  }

  public boolean save(long tenantId, PayoutOrder payoutOrder, int expectedVersion) {
    Objects.requireNonNull(payoutOrder, "payoutOrder must not be null");
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    LocalDateTime now = ApRowMapper.toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ApDomainMapper mapper = session.getMapper(ApDomainMapper.class);
      int updated = mapper.updatePayoutOrderCas(
          tenantId,
          payoutOrder.providerRequestNo(),
          expectedVersion,
          payoutOrder.providerStatus(),
          payoutOrder.status().name(),
          ApRowMapper.toUtc(payoutOrder.unknownSince()),
          ApRowMapper.toUtc(payoutOrder.lastQueryAt()),
          payoutOrder.queryCount(),
          payoutOrder.reservationHeld(),
          payoutOrder.lateSuccess(),
          now);
      if (updated == 1) {
        session.commit();
        return true;
      }
      if (expectedVersion != 0) {
        session.rollback();
        return false;
      }
      if (mapper.findPayoutOrderVersion(tenantId, payoutOrder.providerRequestNo()) != null) {
        session.rollback();
        return false;
      }
      try {
        mapper.insertPayoutOrder(
            idGenerator.getAsLong(),
            tenantId,
            payoutOrder.payoutNo(),
            payoutOrder.requestId(),
            payoutOrder.channel(),
            payoutOrder.providerRequestNo(),
            payoutOrder.providerStatus(),
            payoutOrder.amount().amount(),
            payoutOrder.amount().currency(),
            payoutOrder.status().name(),
            ApRowMapper.toUtc(payoutOrder.unknownSince()),
            ApRowMapper.toUtc(payoutOrder.lastQueryAt()),
            payoutOrder.queryCount(),
            payoutOrder.version(),
            payoutOrder.reservationHeld(),
            payoutOrder.lateSuccess(),
            now);
        session.commit();
        return true;
      } catch (PersistenceException ex) {
        session.rollback();
        if (ApRowMapper.isUniqueConstraintViolation(ex)) {
          return false;
        }
        throw ex;
      }
    }
  }

  private static PayoutOrder toDomain(Map<String, Object> row) {
    String currency = ApRowMapper.asString(row, "currency");
    return PayoutOrder.restore(
        ApRowMapper.asString(row, "payout_no"),
        ApRowMapper.asLong(row, "request_id"),
        ApRowMapper.asString(row, "channel"),
        ApRowMapper.asString(row, "provider_request_no"),
        new Money(ApRowMapper.asBigDecimal(row, "amount"), currency),
        PayoutStatus.valueOf(ApRowMapper.asString(row, "status")),
        ApRowMapper.asString(row, "provider_status"),
        ApRowMapper.asInstant(row, "unknown_since"),
        ApRowMapper.asInstant(row, "last_query_at"),
        ApRowMapper.asInt(row, "query_count"),
        ApRowMapper.asInt(row, "version"),
        ApRowMapper.asBoolean(row, "reservation_held"),
        ApRowMapper.asBoolean(row, "late_success"));
  }
}
