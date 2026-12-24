package com.company.alop.agreement.application.service;

import com.company.alop.agreement.infrastructure.persistence.mapper.AgreementMapper;
import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS Agreement lifecycle service (DRAFT -> SUBMITTED -> SIGNED -> TERMINATING -> CLOSED).
 * Never uses SELECT ... FOR UPDATE.
 */
public class AgreementLifecycleService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;
  private final JdbcAuditLogWriter auditLogWriter;
  private volatile FinanceCloseReadinessPort financeCloseReadinessPort;

  public void setFinanceCloseReadinessPort(FinanceCloseReadinessPort financeCloseReadinessPort) {
    this.financeCloseReadinessPort = financeCloseReadinessPort;
  }

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(14);

  public AgreementLifecycleService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC(), null, null);
  }

  public AgreementLifecycleService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null, null);
  }

  public AgreementLifecycleService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this(dataSource, idGenerator, clock, outboxStore, internalContextProvider, null);
  }

  public AgreementLifecycleService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      JdbcAuditLogWriter auditLogWriter) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(AgreementMapper.class),
            List.of("mapper/AgreementMapper.xml")),
        idGenerator,
        clock,
        outboxStore,
        internalContextProvider,
        auditLogWriter);
  }

  public AgreementLifecycleService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      JdbcAuditLogWriter auditLogWriter) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
    this.auditLogWriter = auditLogWriter;
  }

  public record AgreementRecord(
      long id, long tenantId, String agreementNo, String agreementType, long customerId,
      long sourceReservationId, String status, int version) {
  }

  public AgreementRecord createDraft(
      long tenantId, String agreementNo, String agreementType, long customerId,
      long quotationVersionId, long reservationId, Instant startTime, Instant endTime,
      String currency, BigDecimal totalAmount, BigDecimal depositAmount) throws SQLException {
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    String normNo = agreementNo.trim();
    String normType = agreementType.trim();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AgreementMapper.class).insertAgreement(
          id, tenantId, normNo, normType, customerId, quotationVersionId, reservationId,
          toUtc(startTime), toUtc(endTime), currency, totalAmount,
          depositAmount != null ? depositAmount : BigDecimal.ZERO, now);
    }
    return new AgreementRecord(id, tenantId, normNo, normType, customerId, reservationId, "DRAFT", 0);
  }

  public Optional<AgreementRecord> findAgreement(long tenantId, long agreementId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> r = session.getMapper(AgreementMapper.class).findAgreement(tenantId, agreementId);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new AgreementRecord(
          toLong(col(r, "id")), toLong(col(r, "tenant_id")), toStr(col(r, "agreement_no")),
          toStr(col(r, "agreement_type")), toLong(col(r, "customer_id")),
          toLong(col(r, "source_reservation_id")), toStr(col(r, "status")), toInt(col(r, "version"))));
    }
  }

  public List<Map<String, Object>> listCustomerAgreements(long tenantId, long customerId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AgreementMapper.class).listMyAgreements(tenantId, customerId);
    }
  }

  public Map<String, Object> findCustomerHandover(long tenantId, long handoverId, long customerId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AgreementMapper.class).findMyHandover(tenantId, handoverId, customerId);
    }
  }

  public void submit(long tenantId, long agreementId, int expectedVersion) throws SQLException {
    transition(tenantId, agreementId, "DRAFT", "SUBMITTED", expectedVersion);
  }

  public void sign(long tenantId, long agreementId, int expectedVersion, String requestId) throws SQLException {
    AgreementRecord current = findAgreement(tenantId, agreementId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        AgreementMapper mapper = session.getMapper(AgreementMapper.class);
        if (mapper.signAgreement(tenantId, agreementId, expectedVersion, nowDt) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        mapper.insertSignProcess(
            idGenerator.getAsLong(), tenantId, agreementId, current.sourceReservationId(), requestId, nowDt);
        if (outboxStore != null && internalContextProvider != null) {
          enqueueAgreementSigned(session, mapper, tenantId, agreementId, expectedVersion + 1, now);
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, null, "AGREEMENT", agreementId, "AGREEMENT_SIGNED",
              "{\"status\":\"SUBMITTED\",\"version\":" + expectedVersion + "}",
              "{\"status\":\"SIGNED\",\"version\":" + (expectedVersion + 1) + "}",
              null, requestId, now));
        }
        session.commit();
        committed = true;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  private void enqueueAgreementSigned(
      SqlSession session, AgreementMapper mapper, long tenantId, long agreementId, long aggregateVersion, Instant now)
      throws SQLException {
    Map<String, Object> r = mapper.findAgreementForSignedOutbox(tenantId, agreementId);
    if (r == null) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    String agreementNo = toStr(col(r, "agreement_no"));
    String agreementType = toStr(col(r, "agreement_type"));
    long customerId = toLong(col(r, "customer_id"));
    Instant startTime = toInstant(col(r, "start_time"));
    Instant endTime = toInstant(col(r, "end_time"));
    String currency = toStr(col(r, "currency"));
    BigDecimal totalAmount = toDecimal(col(r, "total_amount"));

    List<String> itemsJson = new ArrayList<>();
    for (Map<String, Object> item : mapper.listAgreementItemsForOutbox(tenantId, agreementId)) {
      itemsJson.add("{\"resourceUnitId\":" + toLong(col(item, "resource_unit_id"))
          + ",\"offeringId\":" + toLong(col(item, "offering_id"))
          + ",\"startTime\":\"" + toInstant(col(item, "start_time"))
          + "\",\"endTime\":\"" + toInstant(col(item, "end_time")) + "\"}");
    }
    String eventId = "evt-" + UUID.randomUUID();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"agreement.agreement.signed.v1\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"Agreement\",\"aggregateId\":\"" + agreementId
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + now
        + "\",\"data\":{\"agreementId\":" + agreementId
        + ",\"agreementNo\":\"" + escapeJson(agreementNo)
        + "\",\"customerId\":" + customerId
        + ",\"agreementType\":\"" + escapeJson(agreementType)
        + "\",\"startTime\":\"" + startTime
        + "\",\"endTime\":\"" + endTime
        + "\",\"currency\":\"" + escapeJson(currency)
        + "\",\"totalAmount\":\"" + totalAmount.toPlainString()
        + "\",\"items\":[" + String.join(",", itemsJson) + "]}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "Agreement",
        Long.toString(agreementId), aggregateVersion, "agreement.agreement.signed.v1", "1.0", payload);
    outboxStore.enqueue(session.getConnection(), internalContextProvider.context(), "alop-agreement", evt);
  }

  public void requestTermination(long tenantId, long agreementId, int expectedVersion) throws SQLException {
    transition(tenantId, agreementId, "SIGNED", "TERMINATING", expectedVersion);
  }

  public void close(long tenantId, long agreementId, int expectedVersion) throws SQLException {
    close(tenantId, agreementId, expectedVersion, "NORMAL_EXPIRY");
  }

  public void close(long tenantId, long agreementId, int expectedVersion, String closureReason)
      throws SQLException {
    if (financeCloseReadinessPort != null) {
      FinanceCloseReadinessPort.CloseReadinessResult gate =
          financeCloseReadinessPort.checkCloseReadiness(tenantId, agreementId);
      if (gate == null || !gate.ready()) {
        String blockers = (gate == null || gate.blockers() == null || gate.blockers().isEmpty())
            ? "FINANCE_GATE_BLOCKED"
            : String.join(",", gate.blockers());
        throw new BusinessException(new ErrorDefinition(
            "AGREEMENT_CLOSE_BLOCKED_BY_FINANCE", 409, false,
            "Agreement cannot enter CLOSED due to finance blockers: " + blockers));
      }
    }
    String reason = (closureReason == null || closureReason.isBlank()) ? "NORMAL_EXPIRY" : closureReason.trim();
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        AgreementMapper mapper = session.getMapper(AgreementMapper.class);
        if (mapper.transitionAgreement(tenantId, agreementId, "TERMINATING", "CLOSED", expectedVersion, nowDt) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (outboxStore != null && internalContextProvider != null) {
          enqueueAgreementClosed(session, mapper, tenantId, agreementId, expectedVersion + 1, reason, now);
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, null, "AGREEMENT", agreementId, "AGREEMENT_CLOSED",
              "{\"status\":\"TERMINATING\",\"version\":" + expectedVersion + "}",
              "{\"status\":\"CLOSED\",\"version\":" + (expectedVersion + 1) + "}",
              reason, null, now));
        }
        session.commit();
        committed = true;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  private void enqueueAgreementClosed(
      SqlSession session, AgreementMapper mapper, long tenantId, long agreementId, long aggregateVersion,
      String closureReason, Instant now) throws SQLException {
    Map<String, Object> r = mapper.findAgreementForClosedOutbox(tenantId, agreementId);
    if (r == null) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    String agreementNo = toStr(col(r, "agreement_no"));
    long customerId = toLong(col(r, "customer_id"));
    String eventId = "evt-" + UUID.randomUUID();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"agreement.agreement.closed.v1\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"Agreement\",\"aggregateId\":\"" + agreementId
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + now
        + "\",\"data\":{\"agreementId\":" + agreementId
        + ",\"agreementNo\":\"" + escapeJson(agreementNo)
        + "\",\"customerId\":" + customerId
        + ",\"closedAt\":\"" + now
        + "\",\"closureReason\":\"" + escapeJson(closureReason)
        + "\",\"settlementCompleted\":true}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "Agreement",
        Long.toString(agreementId), aggregateVersion, "agreement.agreement.closed.v1", "1.0", payload);
    outboxStore.enqueue(session.getConnection(), internalContextProvider.context(), "alop-agreement", evt);
  }

  private void transition(
      long tenantId, long agreementId, String expectedStatus, String targetStatus, int expectedVersion)
      throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      if (session.getMapper(AgreementMapper.class).transitionAgreement(
          tenantId, agreementId, expectedStatus, targetStatus, expectedVersion, toUtc(clock.instant())) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static int toInt(Object val) {
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static BigDecimal toDecimal(Object val) {
    if (val == null) return null;
    if (val instanceof BigDecimal bd) return bd;
    return new BigDecimal(String.valueOf(val));
  }

  private static Instant toInstant(Object val) {
    if (val == null) return null;
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    return Instant.parse(String.valueOf(val));
  }
}
