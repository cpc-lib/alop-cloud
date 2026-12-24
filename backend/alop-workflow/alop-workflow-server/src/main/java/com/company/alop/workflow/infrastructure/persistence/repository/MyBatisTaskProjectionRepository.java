package com.company.alop.workflow.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.workflow.api.enums.WorkflowTaskStatus;
import com.company.alop.workflow.domain.repository.TaskProjectionRepository;
import com.company.alop.workflow.domain.specification.TaskFilterSpecification;
import com.company.alop.workflow.domain.taskprojection.TaskProjection;
import com.company.alop.workflow.infrastructure.persistence.converter.WorkflowPersistenceConverter;
import com.company.alop.workflow.infrastructure.persistence.entity.WorkflowTaskEntity;
import com.company.alop.workflow.infrastructure.persistence.mapper.WorkflowDomainMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus repository implementation for {@link TaskProjection} using optimistic CAS
 * updates on {@code workflow_task} joined with {@code workflow_instance} (zero row locks).
 */
public final class MyBatisTaskProjectionRepository implements TaskProjectionRepository {

    private final SqlSessionFactory sqlSessionFactory;

    public MyBatisTaskProjectionRepository(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public TaskProjection save(TaskProjection task) {
        Objects.requireNonNull(task, "task must not be null");
        WorkflowTaskEntity entity = WorkflowPersistenceConverter.toEntity(task);
        try (SqlSession session = sqlSessionFactory.openSession(false)) {
            WorkflowDomainMapper mapper = session.getMapper(WorkflowDomainMapper.class);
            try {
                Map<String, Object> existing = mapper.findTaskById(entity.tenantId(), entity.id());
                if (existing == null) {
                    mapper.insertTask(
                            entity.id(),
                            entity.tenantId(),
                            entity.workflowInstanceId(),
                            entity.taskKey(),
                            entity.taskName(),
                            entity.assigneeRole(),
                            entity.assigneeId(),
                            entity.status(),
                            entity.decision(),
                            entity.comment(),
                            entity.version(),
                            entity.createdAt(),
                            entity.completedAt());
                } else {
                    int expectedVersion = Math.max(0, entity.version() - 1);
                    int updated = mapper.updateTaskCas(
                            entity.assigneeId(),
                            entity.status(),
                            entity.decision(),
                            entity.comment(),
                            entity.completedAt(),
                            entity.id(),
                            entity.tenantId(),
                            expectedVersion);
                    if (updated != 1) {
                        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
                    }
                }
                session.commit();
            } catch (RuntimeException ex) {
                session.rollback();
                throw ex;
            }
        }
        return task;
    }

    @Override
    public Optional<TaskProjection> findById(long tenantId, long taskId) {
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            Map<String, Object> row = session.getMapper(WorkflowDomainMapper.class).findTaskById(tenantId, taskId);
            return row == null ? Optional.empty() : Optional.of(fromTaskRow(row));
        }
    }

    @Override
    public List<TaskProjection> findByFilter(TaskFilterSpecification filter) {
        Objects.requireNonNull(filter, "filter must not be null");
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            return session.getMapper(WorkflowDomainMapper.class)
                    .findTasksByFilter(
                            filter.tenantId(),
                            filter.status() == null ? null : filter.status().name(),
                            filter.assigneeRole(),
                            filter.assigneeId(),
                            filter.processKey(),
                            filter.businessType(),
                            filter.businessId())
                    .stream()
                    .map(MyBatisTaskProjectionRepository::fromTaskRow)
                    .toList();
        }
    }

    @Override
    public List<TaskProjection> listPendingByTenant(long tenantId) {
        return findByFilter(TaskFilterSpecification.pendingForTenant(tenantId));
    }

    private static TaskProjection fromTaskRow(Map<String, Object> row) {
        Object assigneeObj = col(row, "assignee_id");
        Long assigneeId = assigneeObj == null ? null : ((Number) assigneeObj).longValue();
        Instant createdAt = asInstant(row, "created_at");
        return new TaskProjection(
                asLong(row, "id"),
                asLong(row, "tenant_id"),
                asLong(row, "workflow_instance_id"),
                asString(row, "process_key"),
                asString(row, "business_type"),
                asLong(row, "business_id"),
                asString(row, "task_key"),
                asString(row, "task_name"),
                asString(row, "assignee_role"),
                assigneeId,
                WorkflowTaskStatus.valueOf(asString(row, "status")),
                asString(row, "decision"),
                asString(row, "comment"),
                asInt(row, "version"),
                createdAt == null ? Instant.EPOCH : createdAt,
                asInstant(row, "completed_at"));
    }

    private static Object col(Map<String, Object> row, String key) {
        return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
    }

    private static long asLong(Map<String, Object> row, String key) {
        return ((Number) col(row, key)).longValue();
    }

    private static int asInt(Map<String, Object> row, String key) {
        return ((Number) col(row, key)).intValue();
    }

    private static String asString(Map<String, Object> row, String key) {
        Object value = col(row, key);
        return value == null ? null : value.toString();
    }

    private static Instant asInstant(Map<String, Object> row, String key) {
        Object value = col(row, key);
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof LocalDateTime ldt) {
            return ldt.toInstant(ZoneOffset.UTC);
        }
        if (value instanceof Timestamp ts) {
            return ts.toLocalDateTime().toInstant(ZoneOffset.UTC);
        }
        return null;
    }
}
