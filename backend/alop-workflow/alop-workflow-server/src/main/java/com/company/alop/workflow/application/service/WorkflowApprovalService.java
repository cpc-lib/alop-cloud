package com.company.alop.workflow.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.workflow.infrastructure.persistence.mapper.WorkflowApprovalMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Approval workflow orchestration aligned with {@code spec/alop-v7.0/06-workflow/workflow-spec.md}.
 * Backed by MyBatis-Plus + XML with optimistic CAS on task and instance versions (zero row locks).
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

  private final SqlSessionFactory sqlSessionFactory;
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
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(WorkflowApprovalMapper.class),
        List.of("mapper/WorkflowApprovalMapper.xml")), idGenerator, clock);
  }

  public WorkflowApprovalService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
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
    LocalDateTime now = toUtc(clock.instant());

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

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      WorkflowApprovalMapper wfMapper = session.getMapper(WorkflowApprovalMapper.class);
      try {
        wfMapper.insertInstance(
            instRecordId, tenantId, externalInstanceId, cleanKey, ver,
            businessType.trim(), businessId, starterId, varsJson, now);
        wfMapper.insertInitialTask(taskId, tenantId, instRecordId, now);
        session.commit();
      } catch (RuntimeException ex) {
        session.rollback();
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
    LocalDateTime now = toUtc(clock.instant());
    long instanceRecordId;

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      WorkflowApprovalMapper wfMapper = session.getMapper(WorkflowApprovalMapper.class);
      try {
        Map<String, Object> row = wfMapper.findTaskWithInstanceVersion(taskId, tenantId);
        if (row == null) {
          throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        instanceRecordId = ((Number) col(row, "workflow_instance_id")).longValue();
        int instanceVersion = ((Number) col(row, "instance_version")).intValue();
        if (wfMapper.completeTaskCas(actorId, normalizedDecision, comment, now, taskId, tenantId, expectedTaskVersion) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (wfMapper.completeInstanceCas(normalizedDecision, now, instanceRecordId, tenantId, instanceVersion) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        session.commit();
      } catch (RuntimeException ex) {
        session.rollback();
        throw ex;
      }
    }
    return findInstanceById(tenantId, instanceRecordId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
  }

  public List<WorkflowTaskRecord> listPendingTasks(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(WorkflowApprovalMapper.class).listPendingTasks(tenantId).stream()
          .map(r -> {
            Object assignee = col(r, "assignee_id");
            return new WorkflowTaskRecord(
                ((Number) col(r, "id")).longValue(),
                ((Number) col(r, "tenant_id")).longValue(),
                ((Number) col(r, "workflow_instance_id")).longValue(),
                (String) col(r, "task_key"),
                (String) col(r, "task_name"),
                (String) col(r, "assignee_role"),
                assignee == null ? null : ((Number) assignee).longValue(),
                (String) col(r, "status"),
                (String) col(r, "decision"),
                (String) col(r, "comment"),
                ((Number) col(r, "version")).intValue());
          })
          .toList();
    }
  }

  public Optional<WorkflowInstanceRecord> findInstanceByBusiness(
      long tenantId, String businessType, long businessId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(WorkflowApprovalMapper.class)
          .findInstanceByBusiness(tenantId, businessType, businessId);
      return row == null ? Optional.empty() : Optional.of(mapInstance(row));
    }
  }

  private Optional<WorkflowInstanceRecord> findInstanceById(long tenantId, long id) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(WorkflowApprovalMapper.class).findInstanceById(tenantId, id);
      return row == null ? Optional.empty() : Optional.of(mapInstance(row));
    }
  }

  private static WorkflowInstanceRecord mapInstance(Map<String, Object> r) {
    return new WorkflowInstanceRecord(
        ((Number) col(r, "id")).longValue(),
        ((Number) col(r, "tenant_id")).longValue(),
        (String) col(r, "instance_id"),
        (String) col(r, "process_key"),
        ((Number) col(r, "process_version")).intValue(),
        (String) col(r, "business_type"),
        ((Number) col(r, "business_id")).longValue(),
        ((Number) col(r, "starter_id")).longValue(),
        (String) col(r, "status"),
        ((Number) col(r, "version")).intValue());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }
}
