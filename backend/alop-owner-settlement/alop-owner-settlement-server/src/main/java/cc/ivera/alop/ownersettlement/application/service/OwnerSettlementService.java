package cc.ivera.alop.ownersettlement.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.entity.OwnerSettlementBatchRowEntity;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.entity.PropertyOwnerRowEntity;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.mapper.OwnerSettlementMapper;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS MyBatis-Plus + XML Owner Settlement service (OWN-001).
 */
public class OwnerSettlementService {

  public static final String STATEMENT_APPROVED_EVENT = "owner-settlement.statement.approved.v1";

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private volatile JdbcOutboxStore outboxStore;
  private volatile InternalEventContext.Provider internalContextProvider;

  public void setOutboxSupport(
      JdbcOutboxStore outboxStore, InternalEventContext.Provider internalContextProvider) {
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
  }

  public record PropertyOwnerView(
      long id, long tenantId, String ownerNo, String ownerType, String ownerName,
      String taxNo, String status, int version) {}

  public record OwnerSettlementBatchView(
      long id, long tenantId, String batchNo, long ownerId, LocalDate periodStart, LocalDate periodEnd,
      BigDecimal grossEligibleAmount, BigDecimal deductionAmount, BigDecimal payableAmount,
      String currency, String status, int version) {}

  public OwnerSettlementService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(OwnerSettlementMapper.class),
        List.of("mapper/OwnerSettlementMapper.xml")), idGenerator, clock);
  }

  public OwnerSettlementService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public long createBatch(
      long tenantId, String batchNo, long ownerId, LocalDate periodStart, LocalDate periodEnd,
      BigDecimal grossAmount, BigDecimal deductionAmount, String currency) throws SQLException {
    long id = idGenerator.getAsLong();
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    BigDecimal payable = grossAmount.subtract(deductionAmount);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OwnerSettlementMapper.class).insertBatch(
          id, tenantId, batchNo, ownerId, periodStart, periodEnd, grossAmount, deductionAmount, payable, currency, now);
    }
    return id;
  }

  public void approveBatch(long tenantId, long batchId, int expectedVersion) throws SQLException {
    Instant nowInstant = clock.instant();
    LocalDateTime now = LocalDateTime.ofInstant(nowInstant, ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      java.sql.Connection conn = session.getConnection();
      boolean switchedAutoCommit = false;
      boolean committed = false;
      try {
        if (conn.getAutoCommit()) {
          conn.setAutoCommit(false);
          switchedAutoCommit = true;
        }
        OwnerSettlementMapper mapper = session.getMapper(OwnerSettlementMapper.class);
        OwnerSettlementBatchRowEntity batch = mapper.findBatchById(tenantId, batchId);
        if (mapper.approveBatchCas(tenantId, batchId, expectedVersion, now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        JdbcOutboxStore store = this.outboxStore;
        InternalEventContext.Provider ctxProvider = this.internalContextProvider;
        if (store != null && ctxProvider != null && batch != null) {
          String eventId = "evt-" + UUID.randomUUID();
          BigDecimal payableAmt = batch.getPayableAmount() == null ? BigDecimal.ZERO : batch.getPayableAmount();
          String currency = (batch.getCurrency() == null || batch.getCurrency().isBlank()) ? "CNY" : batch.getCurrency();
          LocalDate dueDate = batch.getPeriodEnd() != null
              ? batch.getPeriodEnd().plusDays(15)
              : LocalDate.ofInstant(nowInstant, ZoneOffset.UTC).plusDays(15);
          String payload = "{\"eventId\":\"" + eventId
              + "\",\"eventType\":\"" + STATEMENT_APPROVED_EVENT + "\",\"eventVersion\":\"1.0\""
              + ",\"aggregateType\":\"OwnerSettlementBatch\",\"aggregateId\":\"" + batchId
              + "\",\"aggregateVersion\":" + (expectedVersion + 1L)
              + ",\"tenantId\":" + tenantId
              + ",\"traceId\":\"" + eventId
              + "\",\"occurredAt\":\"" + nowInstant
              + "\",\"data\":{\"settlementBatchId\":" + batchId
              + ",\"ownerId\":" + batch.getOwnerId()
              + ",\"payableAmount\":" + payableAmt.toPlainString()
              + ",\"batchNo\":\"" + escapeJson(batch.getBatchNo())
              + "\",\"currency\":\"" + escapeJson(currency)
              + "\",\"dueDate\":\"" + dueDate + "\"}}";
          OutboxEvent evt = new OutboxEvent(
              idGenerator.getAsLong(), tenantId, eventId, "OwnerSettlementBatch",
              Long.toString(batchId), expectedVersion + 1L, STATEMENT_APPROVED_EVENT, "1.0", payload);
          store.enqueue(conn, ctxProvider.context(), "alop-owner-settlement", evt);
        }
        if (switchedAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        committed = true;
      } finally {
        if (!committed) {
          try {
            if (switchedAutoCommit) {
              conn.rollback();
            } else {
              session.rollback();
            }
          } catch (SQLException ignored) {
          }
        }
        if (switchedAutoCommit) {
          try {
            conn.setAutoCommit(true);
          } catch (SQLException ignored) {
          }
        }
      }
    }
  }

  public boolean markBatchSettled(long tenantId, long batchId) throws SQLException {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OwnerSettlementMapper.class).markBatchSettledCas(tenantId, batchId, now) == 1;
    }
  }

  private static String escapeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  public String findBatchStatus(long tenantId, long batchId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OwnerSettlementMapper.class).findBatchStatus(tenantId, batchId);
    }
  }

  public List<PropertyOwnerView> listPropertyOwners(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OwnerSettlementMapper.class).listPropertyOwners(tenantId).stream()
          .map(r -> new PropertyOwnerView(
              r.getId(), r.getTenantId(), r.getOwnerNo(), r.getOwnerType(),
              r.getOwnerName(), r.getTaxNo(), r.getStatus(),
              r.getVersion() == null ? 0 : r.getVersion()))
          .toList();
    }
  }

  public PropertyOwnerView createPropertyOwner(
      long tenantId, String ownerNo, String ownerType, String ownerName, String taxNo) throws SQLException {
    if (ownerType == null || ownerType.isBlank() || ownerName == null || ownerName.isBlank()) {
      throw new IllegalArgumentException("ownerType and ownerName must not be blank");
    }
    long id = idGenerator.getAsLong();
    String resolvedNo = (ownerNo == null || ownerNo.isBlank()) ? "OWN-" + id : ownerNo.trim();
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OwnerSettlementMapper.class).insertPropertyOwner(
          id, tenantId, resolvedNo, ownerType.trim(), ownerName.trim(), taxNo, now);
    }
    return new PropertyOwnerView(id, tenantId, resolvedNo, ownerType.trim(), ownerName.trim(), taxNo, "ACTIVE", 0);
  }

  public List<OwnerSettlementBatchView> listSettlementBatches(long tenantId, Long ownerId, String status)
      throws SQLException {
    String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OwnerSettlementMapper.class)
          .listSettlementBatches(tenantId, ownerId, cleanStatus).stream()
          .map(r -> new OwnerSettlementBatchView(
              r.getId(), r.getTenantId(), r.getBatchNo(), r.getOwnerId(),
              r.getPeriodStart(), r.getPeriodEnd(),
              r.getGrossEligibleAmount() == null ? BigDecimal.ZERO : r.getGrossEligibleAmount(),
              r.getDeductionAmount() == null ? BigDecimal.ZERO : r.getDeductionAmount(),
              r.getPayableAmount() == null ? BigDecimal.ZERO : r.getPayableAmount(),
              r.getCurrency(), r.getStatus(),
              r.getVersion() == null ? 0 : r.getVersion()))
          .toList();
    }
  }

  public OwnerSettlementBatchView createSettlementBatch(
      long tenantId, String batchNo, long ownerId, LocalDate periodStart, LocalDate periodEnd,
      BigDecimal grossAmount, BigDecimal deductionAmount, String currency) throws SQLException {
    if (periodStart == null || periodEnd == null || currency == null || currency.isBlank()) {
      throw new IllegalArgumentException("periodStart, periodEnd, currency are required");
    }
    BigDecimal resolvedGross = grossAmount != null ? grossAmount : BigDecimal.ZERO;
    BigDecimal resolvedDeduction = deductionAmount != null ? deductionAmount : BigDecimal.ZERO;
    String resolvedCurrency = currency.trim().toUpperCase(Locale.ROOT);
    String resolvedNo = (batchNo == null || batchNo.isBlank())
        ? "OSB-" + idGenerator.getAsLong() : batchNo.trim();
    long id = createBatch(tenantId, resolvedNo, ownerId, periodStart, periodEnd,
        resolvedGross, resolvedDeduction, resolvedCurrency);
    return new OwnerSettlementBatchView(
        id, tenantId, resolvedNo, ownerId, periodStart, periodEnd,
        resolvedGross, resolvedDeduction, resolvedGross.subtract(resolvedDeduction),
        resolvedCurrency, "DRAFT", 0);
  }
}
