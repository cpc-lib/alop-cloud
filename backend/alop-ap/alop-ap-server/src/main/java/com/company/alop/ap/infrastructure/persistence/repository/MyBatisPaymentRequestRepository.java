package com.company.alop.ap.infrastructure.persistence.repository;

import com.company.alop.ap.api.enums.PaymentRequestStatus;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import com.company.alop.ap.domain.repository.PaymentRequestRepository;
import com.company.alop.ap.infrastructure.persistence.mapper.ApDomainMapper;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus XML backed, tenant-isolated optimistic-CAS {@link PaymentRequestRepository}. */
public class MyBatisPaymentRequestRepository implements PaymentRequestRepository {
  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public MyBatisPaymentRequestRepository(SqlSessionFactory sqlSessionFactory) {
    this(sqlSessionFactory, new SnowflakeIdGenerator(15L)::nextId, Clock.systemUTC());
  }

  public MyBatisPaymentRequestRepository(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<PaymentRequest> findById(long tenantId, long requestId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ApDomainMapper mapper = session.getMapper(ApDomainMapper.class);
      Map<String, Object> header = mapper.findPaymentRequestById(tenantId, requestId);
      if (header == null) {
        return Optional.empty();
      }
      String currency = ApRowMapper.asString(header, "currency");
      List<Map<String, Object>> itemRows = mapper.findPaymentRequestItems(tenantId, requestId);
      List<PaymentRequestItem> items = itemRows.stream()
          .map(row -> new PaymentRequestItem(
              ApRowMapper.asLong(row, "payable_id"),
              new Money(ApRowMapper.asBigDecimal(row, "amount"), currency)))
          .toList();
      return Optional.of(PaymentRequest.restore(
          ApRowMapper.asLong(header, "id"),
          ApRowMapper.asLong(header, "tenant_id"),
          ApRowMapper.asString(header, "request_no"),
          ApRowMapper.asLong(header, "supplier_id"),
          new Money(ApRowMapper.asBigDecimal(header, "requested_amount"), currency),
          items,
          PaymentRequestStatus.valueOf(ApRowMapper.asString(header, "status")),
          ApRowMapper.asInt(header, "version")));
    }
  }

  @Override
  public boolean hasActiveRequestForPayable(long tenantId, long payableId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(ApDomainMapper.class)
          .countActiveRequestsForPayable(tenantId, payableId) > 0;
    }
  }

  @Override
  public boolean save(PaymentRequest request, int expectedVersion) {
    Objects.requireNonNull(request, "request must not be null");
    LocalDateTime now = ApRowMapper.toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ApDomainMapper mapper = session.getMapper(ApDomainMapper.class);
      int updated = mapper.updatePaymentRequestCas(
          request.tenantId(),
          request.id(),
          expectedVersion,
          request.status().name(),
          now);
      if (updated == 1) {
        session.commit();
        return true;
      }
      if (expectedVersion != 0) {
        session.rollback();
        return false;
      }
      if (mapper.findPaymentRequestVersion(request.tenantId(), request.id()) != null) {
        session.rollback();
        return false;
      }
      try {
        mapper.insertPaymentRequest(
            request.id(),
            request.tenantId(),
            request.requestNo(),
            request.supplierId(),
            request.currency(),
            request.requestedAmount().amount(),
            request.status().name(),
            null,
            request.version(),
            now);
        for (PaymentRequestItem item : request.items()) {
          mapper.insertPaymentRequestItem(
              idGenerator.getAsLong(),
              request.tenantId(),
              request.id(),
              item.payableId(),
              item.amount().amount());
        }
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
}
