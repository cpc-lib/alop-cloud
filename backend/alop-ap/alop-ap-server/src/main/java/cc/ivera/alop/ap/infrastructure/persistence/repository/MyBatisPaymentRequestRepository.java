package cc.ivera.alop.ap.infrastructure.persistence.repository;

import cc.ivera.alop.ap.api.enums.PaymentRequestStatus;
import cc.ivera.alop.ap.domain.model.Money;
import cc.ivera.alop.ap.domain.paymentrequest.PaymentRequest;
import cc.ivera.alop.ap.domain.paymentrequest.PaymentRequestItem;
import cc.ivera.alop.ap.domain.repository.PaymentRequestRepository;
import cc.ivera.alop.ap.infrastructure.persistence.entity.PaymentRequestItemRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.entity.PaymentRequestRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.mapper.ApDomainMapper;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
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
      PaymentRequestRowEntity header = mapper.findPaymentRequestById(tenantId, requestId);
      if (header == null) {
        return Optional.empty();
      }
      String currency = header.getCurrency();
      List<PaymentRequestItemRowEntity> itemRows = mapper.findPaymentRequestItems(tenantId, requestId);
      List<PaymentRequestItem> items = itemRows.stream()
          .map(row -> new PaymentRequestItem(
              row.getPayableId(),
              new Money(row.getAmount(), currency)))
          .toList();
      return Optional.of(PaymentRequest.restore(
          header.getId(),
          header.getTenantId(),
          header.getRequestNo(),
          header.getSupplierId(),
          new Money(header.getRequestedAmount(), currency),
          items,
          PaymentRequestStatus.valueOf(header.getStatus()),
          header.getVersion() == null ? 0 : header.getVersion()));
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
        List<PaymentRequestItem> sortedItems = request.items().stream()
            .sorted(java.util.Comparator.comparingLong(PaymentRequestItem::payableId))
            .toList();
        for (PaymentRequestItem item : sortedItems) {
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
