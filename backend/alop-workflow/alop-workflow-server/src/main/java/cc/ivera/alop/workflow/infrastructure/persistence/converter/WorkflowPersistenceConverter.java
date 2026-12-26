package cc.ivera.alop.workflow.infrastructure.persistence.converter;

import cc.ivera.alop.workflow.api.enums.WorkflowProcessStatus;
import cc.ivera.alop.workflow.api.enums.WorkflowTaskStatus;
import cc.ivera.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import cc.ivera.alop.workflow.domain.model.CompactWorkflowVariables;
import cc.ivera.alop.workflow.domain.taskprojection.TaskProjection;
import cc.ivera.alop.workflow.infrastructure.integration.CompactVariableSerializer;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.WorkflowInstanceEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.WorkflowInstanceRowEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.WorkflowTaskEntity;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Converts between workflow domain aggregates, persistence entities, and MyBatis result maps. */
public final class WorkflowPersistenceConverter {

    private WorkflowPersistenceConverter() {}

    public static WorkflowInstanceEntity toEntity(BusinessProcessLink link) {
        Objects.requireNonNull(link, "link must not be null");
        return new WorkflowInstanceEntity(
                link.id(),
                link.tenantId(),
                link.instanceId(),
                link.processKey(),
                link.processVersion(),
                link.businessType(),
                link.businessId(),
                link.starterId(),
                link.status().name(),
                CompactVariableSerializer.toJson(link.variables()),
                link.version(),
                toUtcLocalDateTime(link.startedAt()),
                toUtcLocalDateTime(link.completedAt()));
    }

    public static BusinessProcessLink toDomain(WorkflowInstanceEntity entity) {
        Objects.requireNonNull(entity, "entity must not be null");
        CompactWorkflowVariables variables = CompactVariableSerializer.fromJson(
                entity.variablesJson(), entity.tenantId(), entity.businessId());
        return new BusinessProcessLink(
                entity.id(),
                entity.tenantId(),
                entity.instanceId(),
                entity.processKey(),
                entity.processVersion(),
                entity.businessType(),
                entity.businessId(),
                entity.starterId(),
                variables,
                WorkflowProcessStatus.valueOf(entity.status()),
                entity.version(),
                toInstant(entity.startedAt()),
                toInstant(entity.completedAt()));
    }

    public static WorkflowTaskEntity toEntity(TaskProjection task) {
        Objects.requireNonNull(task, "task must not be null");
        return new WorkflowTaskEntity(
                task.id(),
                task.tenantId(),
                task.workflowInstanceId(),
                task.taskKey(),
                task.taskName(),
                task.assigneeRole(),
                task.assigneeId(),
                task.status().name(),
                task.decision(),
                task.comment(),
                task.version(),
                toUtcLocalDateTime(task.createdAt()),
                toUtcLocalDateTime(task.completedAt()));
    }

    public static TaskProjection toDomain(
            WorkflowTaskEntity entity,
            String processKey,
            String businessType,
            long businessId) {
        Objects.requireNonNull(entity, "entity must not be null");
        return new TaskProjection(
                entity.id(),
                entity.tenantId(),
                entity.workflowInstanceId(),
                processKey,
                businessType,
                businessId,
                entity.taskKey(),
                entity.taskName(),
                entity.assigneeRole(),
                entity.assigneeId(),
                WorkflowTaskStatus.valueOf(entity.status()),
                entity.decision(),
                entity.comment(),
                entity.version(),
                toInstant(entity.createdAt()),
                toInstant(entity.completedAt()));
    }

    public static BusinessProcessLink fromInstanceRow(WorkflowInstanceRowEntity row) {
        Objects.requireNonNull(row, "row must not be null");
        long tenantId = row.getTenantId();
        long businessId = row.getBusinessId();
        CompactWorkflowVariables variables = CompactVariableSerializer.fromJson(
                row.getVariablesJson(), tenantId, businessId);
        Instant startedAt = toInstant(row.getStartedAt());
        return new BusinessProcessLink(
                row.getId(),
                tenantId,
                row.getInstanceId(),
                row.getProcessKey(),
                row.getProcessVersion(),
                row.getBusinessType(),
                businessId,
                row.getStarterId(),
                variables,
                WorkflowProcessStatus.valueOf(row.getStatus()),
                row.getVersion(),
                startedAt == null ? Instant.EPOCH : startedAt,
                toInstant(row.getCompletedAt()));
    }

    public static BusinessProcessLink fromInstanceRow(Map<String, Object> row) {
        Objects.requireNonNull(row, "row must not be null");
        long tenantId = asLong(row, "tenant_id");
        long businessId = asLong(row, "business_id");
        String varsJson = asString(row, "variables_json");
        CompactWorkflowVariables variables = CompactVariableSerializer.fromJson(varsJson, tenantId, businessId);
        Instant startedAt = asInstant(row, "started_at");
        return new BusinessProcessLink(
                asLong(row, "id"),
                tenantId,
                asString(row, "instance_id"),
                asString(row, "process_key"),
                asInt(row, "process_version"),
                asString(row, "business_type"),
                businessId,
                asLong(row, "starter_id"),
                variables,
                WorkflowProcessStatus.valueOf(asString(row, "status")),
                asInt(row, "version"),
                startedAt == null ? Instant.EPOCH : startedAt,
                asInstant(row, "completed_at"));
    }

    private static LocalDateTime toUtcLocalDateTime(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toInstant(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.toInstant(ZoneOffset.UTC);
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
