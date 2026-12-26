package cc.ivera.alop.workflow.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.workflow.api.enums.WorkflowTaskStatus;
import cc.ivera.alop.workflow.domain.repository.TaskProjectionRepository;
import cc.ivera.alop.workflow.domain.specification.TaskFilterSpecification;
import cc.ivera.alop.workflow.domain.taskprojection.TaskProjection;
import cc.ivera.alop.workflow.infrastructure.persistence.converter.WorkflowPersistenceConverter;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.WorkflowTaskEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.WorkflowTaskRowEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.mapper.WorkflowDomainMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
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
                WorkflowTaskRowEntity existing = mapper.findTaskById(entity.tenantId(), entity.id());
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
            WorkflowTaskRowEntity row = session.getMapper(WorkflowDomainMapper.class).findTaskById(tenantId, taskId);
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

    private static TaskProjection fromTaskRow(WorkflowTaskRowEntity row) {
        Instant createdAt = toInstant(row.getCreatedAt());
        return new TaskProjection(
                row.getId(),
                row.getTenantId(),
                row.getWorkflowInstanceId(),
                row.getProcessKey(),
                row.getBusinessType(),
                row.getBusinessId(),
                row.getTaskKey(),
                row.getTaskName(),
                row.getAssigneeRole(),
                row.getAssigneeId(),
                WorkflowTaskStatus.valueOf(row.getStatus()),
                row.getDecision(),
                row.getComment(),
                row.getVersion(),
                createdAt == null ? Instant.EPOCH : createdAt,
                toInstant(row.getCompletedAt()));
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
