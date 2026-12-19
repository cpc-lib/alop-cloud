package com.company.alop.operations.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free Operations work-order lifecycle service (OPEN -> ASSIGNED -> COMPLETED).
 */
public class OperationsWorkOrderService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;

  public OperationsWorkOrderService(DataSource dataSource, LongSupplier idGenerator) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public long createWorkOrder(
      long tenantId, String workOrderNo, String type, Long resourceUnitId,
      String priority, Instant slaDueAt, String description) throws SQLException {
    long id = idGenerator.getAsLong();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO operation_work_order (id, tenant_id, work_order_no, work_order_type, resource_unit_id, "
                 + "priority, status, sla_due_at, description) VALUES (?, ?, ?, ?, ?, ?, 'OPEN', ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, workOrderNo);
      ps.setString(4, type);
      if (resourceUnitId == null) ps.setNull(5, java.sql.Types.BIGINT); else ps.setLong(5, resourceUnitId);
      ps.setString(6, priority);
      ps.setTimestamp(7, slaDueAt == null ? null : Timestamp.from(slaDueAt));
      ps.setString(8, description);
      ps.executeUpdate();
    }
    return id;
  }

  public long createWorkOrderForCustomer(
      long tenantId, long customerId, String workOrderNo, String type, Long resourceUnitId,
      String priority, Instant slaDueAt, String description) throws SQLException {
    long id = idGenerator.getAsLong();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO operation_work_order (id, tenant_id, work_order_no, work_order_type, resource_unit_id, "
                 + "customer_id, priority, status, sla_due_at, description) VALUES (?, ?, ?, ?, ?, ?, ?, 'OPEN', ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, workOrderNo);
      ps.setString(4, type);
      if (resourceUnitId == null) ps.setNull(5, java.sql.Types.BIGINT); else ps.setLong(5, resourceUnitId);
      ps.setLong(6, customerId);
      ps.setString(7, priority);
      ps.setTimestamp(8, slaDueAt == null ? null : Timestamp.from(slaDueAt));
      ps.setString(9, description);
      ps.executeUpdate();
    }
    return id;
  }

  public void assignAndComplete(long tenantId, long workOrderId, long assigneeId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE operation_work_order SET assignee_id = ?, status = 'COMPLETED' "
                 + "WHERE tenant_id = ? AND id = ? AND status = 'OPEN'")) {
      ps.setLong(1, assigneeId);
      ps.setLong(2, tenantId);
      ps.setLong(3, workOrderId);
      if (ps.executeUpdate() != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  public String findStatus(long tenantId, long workOrderId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement("SELECT status FROM operation_work_order WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, workOrderId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getString("status") : null;
      }
    }
  }
}
