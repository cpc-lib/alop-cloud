package cc.ivera.alop.agreement.application.service;

import cc.ivera.alop.agreement.infrastructure.persistence.entity.AgreementItemRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.AgreementRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.HandoverOrderRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.mapper.AgreementMapper;
import cc.ivera.alop.framework.audit.AuditLogEntry;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
      AgreementRowEntity r = session.getMapper(AgreementMapper.class).findAgreement(tenantId, agreementId);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new AgreementRecord(
          r.getId(), r.getTenantId(), r.getAgreementNo(),
          r.getAgreementType(), r.getCustomerId(),
          r.getSourceReservationId(), r.getStatus(), r.getVersion() == null ? 0 : r.getVersion()));
    }
  }

  public List<Map<String, Object>> listCustomerAgreements(long tenantId, long customerId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AgreementMapper.class).listMyAgreements(tenantId, customerId).stream()
          .map(AgreementLifecycleService::toAgreementSummaryMap)
          .toList();
    }
  }

  public Map<String, Object> findCustomerHandover(long tenantId, long handoverId, long customerId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      HandoverOrderRowEntity h = session.getMapper(AgreementMapper.class)
          .findMyHandover(tenantId, handoverId, customerId);
      return h == null ? null : toHandoverMap(h);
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
    AgreementRowEntity r = mapper.findAgreementForSignedOutbox(tenantId, agreementId);
    if (r == null) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    String agreementNo = r.getAgreementNo();
    String agreementType = r.getAgreementType();
    long customerId = r.getCustomerId();
    Instant startTime = toInstant(r.getStartTime());
    Instant endTime = toInstant(r.getEndTime());
    String currency = r.getCurrency();
    BigDecimal totalAmount = r.getTotalAmount();

    List<String> itemsJson = new ArrayList<>();
    for (AgreementItemRowEntity item : mapper.listAgreementItemsForOutbox(tenantId, agreementId)) {
      itemsJson.add("{\"resourceUnitId\":" + item.getResourceUnitId()
          + ",\"offeringId\":" + item.getOfferingId()
          + ",\"startTime\":\"" + toInstant(item.getStartTime())
          + "\",\"endTime\":\"" + toInstant(item.getEndTime()) + "\"}");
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
    AgreementRowEntity r = mapper.findAgreementForClosedOutbox(tenantId, agreementId);
    if (r == null) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    String agreementNo = r.getAgreementNo();
    long customerId = r.getCustomerId();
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

  private static Map<String, Object> toAgreementSummaryMap(AgreementRowEntity r) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", r.getId());
    m.put("agreement_no", r.getAgreementNo());
    m.put("agreement_type", r.getAgreementType());
    m.put("customer_id", r.getCustomerId());
    m.put("start_time", r.getStartTime());
    m.put("end_time", r.getEndTime());
    m.put("currency", r.getCurrency());
    m.put("total_amount", r.getTotalAmount());
    m.put("deposit_amount", r.getDepositAmount());
    m.put("status", r.getStatus());
    m.put("version", r.getVersion());
    return m;
  }

  private static Map<String, Object> toHandoverMap(HandoverOrderRowEntity h) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", h.getId());
    m.put("handover_no", h.getHandoverNo());
    m.put("agreement_id", h.getAgreementId());
    m.put("handover_type", h.getHandoverType());
    m.put("planned_at", h.getPlannedAt());
    m.put("completed_at", h.getCompletedAt());
    m.put("status", h.getStatus());
    m.put("signed_file_id", h.getSignedFileId());
    return m;
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }
}
