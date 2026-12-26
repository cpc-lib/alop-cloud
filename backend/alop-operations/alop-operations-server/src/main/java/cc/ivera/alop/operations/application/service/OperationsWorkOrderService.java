package cc.ivera.alop.operations.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.operations.infrastructure.persistence.entity.WorkOrderRowEntity;
import cc.ivera.alop.operations.infrastructure.persistence.mapper.OperationsWorkOrderMapper;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free MyBatis-Plus + XML Operations work-order lifecycle service (OPEN -> ASSIGNED -> COMPLETED).
 */
public class OperationsWorkOrderService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;

  public OperationsWorkOrderService(DataSource dataSource, LongSupplier idGenerator) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(OperationsWorkOrderMapper.class),
        List.of("mapper/OperationsWorkOrderMapper.xml")), idGenerator);
  }

  public OperationsWorkOrderService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public long createWorkOrder(
      long tenantId, String workOrderNo, String type, Long resourceUnitId,
      String priority, Instant slaDueAt, String description) throws SQLException {
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OperationsWorkOrderMapper.class).insertWorkOrder(
          id, tenantId, workOrderNo, type, resourceUnitId, priority, toUtc(slaDueAt), description);
    }
    return id;
  }

  public long createWorkOrderForCustomer(
      long tenantId, long customerId, String workOrderNo, String type, Long resourceUnitId,
      String priority, Instant slaDueAt, String description) throws SQLException {
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OperationsWorkOrderMapper.class).insertWorkOrderForCustomer(
          id, tenantId, customerId, workOrderNo, type, resourceUnitId, priority, toUtc(slaDueAt), description);
    }
    return id;
  }

  public void assignAndComplete(long tenantId, long workOrderId, long assigneeId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      if (session.getMapper(OperationsWorkOrderMapper.class)
          .assignAndCompleteCas(tenantId, workOrderId, assigneeId) != 1) {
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
