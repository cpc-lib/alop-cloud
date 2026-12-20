package com.company.alop.operations.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.operations.infrastructure.persistence.mapper.OperationsWorkOrderMapper;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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

  public List<Map<String, Object>> listCustomerWorkOrders(long tenantId, long customerId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OperationsWorkOrderMapper.class).listCustomerWorkOrders(tenantId, customerId);
    }
  }

  public Map<String, Object> findCustomerWorkOrder(long tenantId, long workOrderId, long customerId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OperationsWorkOrderMapper.class).findCustomerWorkOrder(tenantId, workOrderId, customerId);
    }
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
