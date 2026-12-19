package com.company.alop.workflow.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Approval workflow orchestration aligned with {@code spec/alop-v7.0/06-workflow/workflow-spec.md}.
 * Uses optimistic CAS on task and instance versions (zero {@code FOR UPDATE}).
 */
public class WorkflowApprovalService {

  public static final Set<String> ALLOWED_PROCESS_KEYS = Set.of(
      "asset-entry-approval",
      "valuation-approval",
      "special-price-approval",
      "agreement-approval",
      "agreement-change-approval",
      "refund-approval",
      "manual-collection-approval",
      "invoice-red-flush-approval",
      "finance-adjustment-approval",
      "reconciliation-exception-approval"
  );

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final ObjectMapper mapper = new ObjectMapper();

  public record WorkflowInstanceRecord(
      long id, long tenantId, String instanceId, String processKey, int processVersion,
      String businessType, long businessId, long starterId, String status, int version) {}

  public record WorkflowTaskRecord(
      long id, long tenantId, long instanceRecordId, String taskKey, String taskName,
      String assigneeRole, Long assigneeId, String status, String decision, String comment, int version) {}

  public record StartResult(WorkflowInstanceRecord instance, WorkflowTaskRecord initialTask) {}

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(35);

  public WorkflowApprovalService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public WorkflowApprovalService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public StartResult startProcess(
      long tenantId,
      long starterId,
      String processKey,
      int processVersion,
      String businessType,
      long businessId,
      String amountLevel,
      String discountLevel,
      String creditLevel) throws SQLException {
    if (tenantId <= 0 || starterId <= 0 || businessType == null || businessType.isBlank() || businessId <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    if (processKey == null || !ALLOWED_PROCESS_KEYS.contains(processKey.trim())) {
      throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
    }
    String cleanKey = processKey.trim();
    int ver = processVersion > 0 ? processVersion : 1;
    long instRecordId = idGenerator.getAsLong();
    long taskId = idGenerator.getAsLong();
    String externalInstanceId = "wf-" + tenantId + "-" + instRecordId;
    Instant now = clock.instant();

    Map<String, Object> compactVars = new LinkedHashMap<>();
    compactVars.put("tenantId", tenantId);
    compactVars.put("businessId", businessId);
    if (amountLevel != null && !amountLevel.isBlank()) compactVars.put("amountLevel", amountLevel.trim());
    if (discountLevel != null && !discountLevel.isBlank()) compactVars.put("discountLevel", discountLevel.trim());
    if (creditLevel != null && !creditLevel.isBlank()) compactVars.put("creditLevel", creditLevel.trim());
    String varsJson;
    try {
      varsJson = mapper.writeValueAsString(compactVars);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize workflow compact variables", ex);
    }

    try (Connection conn = dataSource.getConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO workflow_instance (id, tenant_id, instance_id, process_key, process_version, "
                + "business_type, business_id, starter_id, status, variables_json, version, started_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'RUNNING', ?, 0, ?)")) {
          ps.setLong(1, instRecordId);
          ps.setLong(2, tenantId);
          ps.setString(3, externalInstanceId);
          ps.setString(4, cleanKey);
          ps.setInt(5, ver);
          ps.setString(6, businessType.trim());
          ps.setLong(7, businessId);
          ps.setLong(8, starterId);
          ps.setString(9, varsJson);
          ps.setTimestamp(10, Timestamp.from(now));
          ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO workflow_task (id, tenant_id, workflow_instance_id, task_key, task_name, "
                + "assignee_role, status, version, created_at) "
                + "VALUES (?, ?, ?, 'approver', 'Approver Review', 'TENANT_ADMIN', 'PENDING', 0, ?)")) {
          ps.setLong(1, taskId);
          ps.setLong(2, tenantId);
          ps.setLong(3, instRecordId);
          ps.setTimestamp(4, Timestamp.from(now));
          ps.executeUpdate();
        }
        conn.commit();
      } catch (SQLException | RuntimeException ex) {
        conn.rollback();
        throw ex;
      }
    }

    return new StartResult(
        new WorkflowInstanceRecord(instRecordId, tenantId, externalInstanceId, cleanKey, ver,
            businessType.trim(), businessId, starterId, "RUNNING", 0),
        new WorkflowTaskRecord(taskId, tenantId, instRecordId, "approver", "Approver Review",
            "TENANT_ADMIN", null, "PENDING", null, null, 0));
  }

  public WorkflowInstanceRecord completeTask(
      long tenantId, long actorId, long taskId, String decision, String comment, int expectedTaskVersion)
      throws SQLException {
    String normalizedDecision = "APPROVED".equalsIgnoreCase(decision) ? "APPROVED"
        : ("REJECTED".equalsIgnoreCase(decision) ? "REJECTED" : null);
    if (normalizedDecision == null) {
      throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
    }
    Instant now = clock.instant();
    long instanceRecordId;
    int instanceVersion;

    try (Connection conn = dataSource.getConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "SELECT t.workflow_instance_id, i.version FROM workflow_task t "
                + "INNER JOIN workflow_instance i ON i.id=t.workflow_instance_id AND i.tenant_id=t.tenant_id "
                + "WHERE t.id=? AND t.tenant_id=?")) {
          ps.setLong(1, taskId);
          ps.setLong(2, tenantId);
          try (ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
              throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
            }
            instanceRecordId = rs.getLong(1);
            instanceVersion = rs.getInt(2);
          }
        }
        try (PreparedStatement updTask = conn.prepareStatement(
            "UPDATE workflow_task SET assignee_id=?, status=?, decision=?, comment=?, version=version+1, completed_at=? "
                + "WHERE id=? AND tenant_id=? AND status='PENDING' AND version=?")) {
          updTask.setLong(1, actorId);
          updTask.setString(2, normalizedDecision);
          updTask.setString(3, normalizedDecision);
          updTask.setString(4, comment);
          updTask.setTimestamp(5, Timestamp.from(now));
          updTask.setLong(6, taskId);
          updTask.setLong(7, tenantId);
          updTask.setInt(8, expectedTaskVersion);
          if (updTask.executeUpdate() != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        try (PreparedStatement updInst = conn.prepareStatement(
            "UPDATE workflow_instance SET status=?, version=version+1, completed_at=? "
                + "WHERE id=? AND tenant_id=? AND status='RUNNING' AND version=?")) {
          updInst.setString(1, normalizedDecision);
          updInst.setTimestamp(2, Timestamp.from(now));
          updInst.setLong(3, instanceRecordId);
          updInst.setLong(4, tenantId);
          updInst.setInt(5, instanceVersion);
          if (updInst.executeUpdate() != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        conn.commit();
      } catch (SQLException | RuntimeException ex) {
        conn.rollback();
        throw ex;
      }
    }
    return findInstanceById(tenantId, instanceRecordId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
  }

  public List<WorkflowTaskRecord> listPendingTasks(long tenantId) throws SQLException {
    List<WorkflowTaskRecord> tasks = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, workflow_instance_id, task_key, task_name, assignee_role, "
                 + "assignee_id, status, decision, comment, version "
                 + "FROM workflow_task WHERE tenant_id=? AND status='PENDING' ORDER BY id ASC")) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          tasks.add(new WorkflowTaskRecord(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("workflow_instance_id"),
              rs.getString("task_key"), rs.getString("task_name"), rs.getString("assignee_role"),
              rs.getObject("assignee_id", Long.class), rs.getString("status"),
              rs.getString("decision"), rs.getString("comment"), rs.getInt("version")));
        }
      }
    }
    return List.copyOf(tasks);
  }

  public Optional<WorkflowInstanceRecord> findInstanceByBusiness(
      long tenantId, String businessType, long businessId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, instance_id, process_key, process_version, business_type, "
                 + "business_id, starter_id, status, version "
                 + "FROM workflow_instance WHERE tenant_id=? AND business_type=? AND business_id=? "
                 + "ORDER BY id DESC LIMIT 1")) {
      ps.setLong(1, tenantId);
      ps.setString(2, businessType);
      ps.setLong(3, businessId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapInstance(rs)) : Optional.empty();
      }
    }
  }

  private Optional<WorkflowInstanceRecord> findInstanceById(long tenantId, long id) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, instance_id, process_key, process_version, business_type, "
                 + "business_id, starter_id, status, version "
                 + "FROM workflow_instance WHERE id=? AND tenant_id=?")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapInstance(rs)) : Optional.empty();
      }
    }
  }

  private static WorkflowInstanceRecord mapInstance(ResultSet rs) throws SQLException {
    return new WorkflowInstanceRecord(
        rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("instance_id"),
        rs.getString("process_key"), rs.getInt("process_version"), rs.getString("business_type"),
        rs.getLong("business_id"), rs.getLong("starter_id"), rs.getString("status"), rs.getInt("version"));
  }
}
