package cc.ivera.alop.notification.application.service;

import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free idempotent Notification service enforcing NOT-001 (dedup_key idempotency + delivery attempt audit).
 */
public class NotificationDispatchService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public NotificationDispatchService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(NotificationMapper.class),
            List.of("mapper/NotificationMapper.xml")),
        idGenerator,
        clock);
  }

  public NotificationDispatchService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public long enqueueIdempotent(
      long tenantId, String messageNo, String category, String businessType, long businessId,
      String ruleCode, String triggerKey, String recipientRefType, String dedupKey) throws SQLException {
    return enqueueIdempotent(
        tenantId, messageNo, category, businessType, businessId,
        ruleCode, triggerKey, recipientRefType, null, dedupKey);
  }

  public long enqueueIdempotent(
      long tenantId, String messageNo, String category, String businessType, long businessId,
      String ruleCode, String triggerKey, String recipientRefType, Long recipientRefId, String dedupKey)
      throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return enqueueWithMapper(
          session.getMapper(NotificationMapper.class),
          tenantId, messageNo, category, businessType, businessId,
          ruleCode, triggerKey, recipientRefType, recipientRefId, null, null, dedupKey);
    }
  }

  public long enqueueIdempotent(
      Connection conn, long tenantId, String messageNo, String category, String businessType,
      long businessId, String ruleCode, String triggerKey, String recipientRefType,
      Long recipientRefId, String businessEventId, String traceId, String dedupKey) throws SQLException {
    // Share caller-owned Connection so the insert stays atomic with the caller's mq_inbox transaction.
    // Do NOT close SqlSession here because DefaultSqlSession.close() closes the supplied Connection.
    SqlSession session = sqlSessionFactory.openSession(conn);
    try {
      return enqueueWithMapper(
          session.getMapper(NotificationMapper.class),
          tenantId, messageNo, category, businessType, businessId,
          ruleCode, triggerKey, recipientRefType, recipientRefId, businessEventId, traceId, dedupKey);
    } finally {
      session.clearCache();
    }
  }

  private long enqueueWithMapper(
      NotificationMapper mapper,
      long tenantId, String messageNo, String category, String businessType,
      long businessId, String ruleCode, String triggerKey, String recipientRefType,
      Long recipientRefId, String businessEventId, String traceId, String dedupKey) throws SQLException {
    Long existing = mapper.findMessageIdByDedupKey(tenantId, dedupKey);
    if (existing != null) {
      return existing;
    }
    long id = idGenerator.getAsLong();
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    boolean includeOptional = recipientRefId != null || businessEventId != null || traceId != null;
    try {
      if (includeOptional) {
        mapper.insertMessageFull(
            id, tenantId, messageNo, category, businessType, businessId,
            businessEventId, ruleCode, triggerKey, recipientRefType, recipientRefId,
            dedupKey, traceId, now, now);
      } else {
        mapper.insertMessageMinimal(
            id, tenantId, messageNo, category, businessType, businessId,
            ruleCode, triggerKey, recipientRefType, dedupKey, now, now);
      }
      return id;
    } catch (PersistenceException dup) {
      Long raced = mapper.findMessageIdByDedupKey(tenantId, dedupKey);
      if (raced != null) {
        return raced;
      }
      if (dup.getCause() instanceof SQLException sqlEx) {
        throw sqlEx;
      }
      throw dup;
    }
  }
}
