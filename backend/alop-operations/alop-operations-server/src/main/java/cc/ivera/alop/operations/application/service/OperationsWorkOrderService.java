package cc.ivera.alop.operations.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.operations.infrastructure.persistence.entity.WorkOrderLogRowEntity;
import cc.ivera.alop.operations.infrastructure.persistence.entity.WorkOrderRowEntity;
import cc.ivera.alop.operations.infrastructure.persistence.mapper.OperationsWorkOrderMapper;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free MyBatis-Plus + XML Operations work-order lifecycle service
 * (OPEN -> ASSIGNED/IN_PROGRESS -> WAITING_VERIFICATION/COMPLETED -> CLOSED).
 */
public class OperationsWorkOrderService {

  public static final ErrorDefinition WORK_ORDER_NOT_FOUND =
      new ErrorDefinition("WORK_ORDER_NOT_FOUND", 404, false, "Work order not found");
  public static final ErrorDefinition WORK_ORDER_ALREADY_CLOSED =
      new ErrorDefinition("WORK_ORDER_ALREADY_CLOSED", 409, false, "Work order is already verified and closed");
  public static final ErrorDefinition WORK_ORDER_NOT_READY_FOR_VERIFY =
      new ErrorDefinition("WORK_ORDER_NOT_READY_FOR_VERIFY", 409, false,
          "Work order must be COMPLETED or WAITING_VERIFICATION before tenant verification");

  private static final Pattern RATING_PREFIX_PAT = Pattern.compile("^\\[RATING:([1-5])]\\s*(.*)$");

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public OperationsWorkOrderService(DataSource dataSource, LongSupplier idGenerator) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(OperationsWorkOrderMapper.class),
        List.of("mapper/OperationsWorkOrderMapper.xml")), idGenerator, Clock.systemUTC());
  }

  public OperationsWorkOrderService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator) {
    this(sqlSessionFactory, idGenerator, Clock.systemUTC());
  }

  public OperationsWorkOrderService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public long createWorkOrder(
      long tenantId, String workOrderNo, String type, Long resourceUnitId,
      String priority, Instant slaDueAt, String description) throws SQLException {
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OperationsWorkOrderMapper.class).insertWorkOrder(
          id, tenantId, workOrderNo, type, resourceUnitId, priority, toUtc(slaDueAt), description, now);
    }
    return id;
  }

  public long createWorkOrderForCustomer(
      long tenantId, long customerId, String workOrderNo, String type, Long resourceUnitId,
      String priority, Instant slaDueAt, String description) throws SQLException {
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OperationsWorkOrderMapper.class).insertWorkOrderForCustomer(
          id, tenantId, customerId, workOrderNo, type, resourceUnitId, priority, toUtc(slaDueAt), description, now);
    }
    return id;
  }

  public void assignAndComplete(long tenantId, long workOrderId, long assigneeId) throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      if (session.getMapper(OperationsWorkOrderMapper.class)
          .assignAndCompleteCas(tenantId, workOrderId, assigneeId, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  public String findStatus(long tenantId, long workOrderId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OperationsWorkOrderMapper.class).findStatus(tenantId, workOrderId);
    }
  }

  public record CustomerWorkOrderSummary(
      long id, String workOrderNo, String workOrderType, Long resourceUnitId,
      String priority, String status, LocalDateTime slaDueAt, String description) {}

  public record CustomerVerificationView(
      long workOrderId, String status, int rating, String comment, Instant verifiedAt) {}

  public List<CustomerWorkOrderSummary> listCustomerWorkOrders(long tenantId, long customerId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OperationsWorkOrderMapper.class).listCustomerWorkOrders(tenantId, customerId).stream()
          .map(OperationsWorkOrderService::toWorkOrderSummary)
          .toList();
    }
  }

  public CustomerWorkOrderSummary findCustomerWorkOrder(long tenantId, long workOrderId, long customerId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      WorkOrderRowEntity r = session.getMapper(OperationsWorkOrderMapper.class)
          .findCustomerWorkOrder(tenantId, workOrderId, customerId);
      return r == null ? null : toWorkOrderSummary(r);
    }
  }

  public CustomerVerificationView verifyAndRateByCustomer(
      long tenantId, long workOrderId, long customerId, int rating, String comment) {
    if (rating < 1 || rating > 5) {
      throw new IllegalArgumentException("rating must be between 1 and 5");
    }
    String cleanComment = comment == null ? "" : comment.trim();
    String storedRemark = "[RATING:" + rating + "] " + (cleanComment.isEmpty() ? "维修验收通过" : cleanComment);
    if (storedRemark.length() > 512) {
      storedRemark = storedRemark.substring(0, 512);
    }
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        OperationsWorkOrderMapper mapper = session.getMapper(OperationsWorkOrderMapper.class);
        WorkOrderRowEntity existing = mapper.findCustomerWorkOrder(tenantId, workOrderId, customerId);
        if (existing == null) {
          throw new BusinessException(WORK_ORDER_NOT_FOUND);
        }
        String curStatus = existing.getStatus();
        if ("CLOSED".equals(curStatus)) {
          throw new BusinessException(WORK_ORDER_ALREADY_CLOSED);
        }
        if (!"COMPLETED".equals(curStatus) && !"WAITING_VERIFICATION".equals(curStatus)) {
          throw new BusinessException(WORK_ORDER_NOT_READY_FOR_VERIFY);
        }
        if (mapper.closeVerifiedWorkOrderCas(tenantId, workOrderId, customerId, nowDt) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        mapper.insertWorkOrderLog(
            idGenerator.getAsLong(),
            tenantId,
            workOrderId,
            "TENANT_VERIFIED_RATED",
            curStatus,
            "CLOSED",
            customerId,
            storedRemark,
            nowDt);
        session.commit();
        committed = true;
        return new CustomerVerificationView(
            workOrderId, "CLOSED", rating, cleanComment.isEmpty() ? "维修验收通过" : cleanComment, now);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public CustomerVerificationView findCustomerVerification(long tenantId, long workOrderId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      WorkOrderLogRowEntity row = session.getMapper(OperationsWorkOrderMapper.class)
          .findLatestCustomerVerificationLog(tenantId, workOrderId);
      if (row == null) {
        return null;
      }
      int rating = 5;
      String comment = row.getRemark() == null ? "" : row.getRemark();
      Matcher m = RATING_PREFIX_PAT.matcher(comment);
      if (m.matches()) {
        rating = Integer.parseInt(m.group(1));
        comment = m.group(2);
      }
      Instant verifiedAt = row.getOccurredAt() == null ? null : row.getOccurredAt().toInstant(ZoneOffset.UTC);
      return new CustomerVerificationView(workOrderId, "CLOSED", rating, comment, verifiedAt);
    } catch (RuntimeException ex) {
      return null;
    }
  }

  public void recordLogBestEffort(
      long tenantId, long workOrderId, String action, String fromStatus, String toStatus,
      Long operatorId, String remark) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      String normRemark = remark == null ? null : (remark.length() > 512 ? remark.substring(0, 512) : remark);
      session.getMapper(OperationsWorkOrderMapper.class).insertWorkOrderLog(
          idGenerator.getAsLong(), tenantId, workOrderId, action, fromStatus, toStatus,
          operatorId, normRemark, toUtc(clock.instant()));
    } catch (RuntimeException ignored) {
      // Best-effort log write for optional test schemas without operation_work_order_log
    }
  }

  private static CustomerWorkOrderSummary toWorkOrderSummary(WorkOrderRowEntity r) {
    return new CustomerWorkOrderSummary(
        r.getId(),
        r.getWorkOrderNo(),
        r.getWorkOrderType(),
        r.getResourceUnitId(),
        r.getPriority(),
        r.getStatus(),
        r.getSlaDueAt(),
        r.getDescription());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
