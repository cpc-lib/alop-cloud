package cc.ivera.alop.workflow.infrastructure.persistence.repository;

import cc.ivera.alop.workflow.domain.processdefinition.WorkflowProcessDefinition;
import cc.ivera.alop.workflow.domain.repository.ProcessDefinitionRepository;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.ProcessDefinitionRowEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.mapper.WorkflowDomainMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus repository implementation for {@link WorkflowProcessDefinition} backed by
 * {@code workflow_process_definition} (tenantId {@code 0} represents platform defaults).
 */
public final class MyBatisProcessDefinitionRepository implements ProcessDefinitionRepository {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Set<String>> STRING_SET_TYPE = new TypeReference<>() {};

    private final SqlSessionFactory sqlSessionFactory;

    public MyBatisProcessDefinitionRepository(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public WorkflowProcessDefinition save(WorkflowProcessDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        String allowedTypesJson = toJson(definition.allowedBusinessTypes());
        try (SqlSession session = sqlSessionFactory.openSession(false)) {
            WorkflowDomainMapper mapper = session.getMapper(WorkflowDomainMapper.class);
            try {
                ProcessDefinitionRowEntity existing = mapper.findProcessDefinitionById(definition.tenantId(), definition.id());
                if (existing == null) {
                    mapper.insertProcessDefinition(
                            definition.id(),
                            definition.tenantId(),
                            definition.processKey(),
                            definition.version(),
                            definition.displayName(),
                            definition.bpmnResourcePath(),
                            allowedTypesJson,
                            definition.active());
                } else {
                    mapper.updateProcessDefinition(
                            definition.tenantId(),
                            definition.id(),
                            definition.displayName(),
                            definition.bpmnResourcePath(),
                            allowedTypesJson,
                            definition.active());
                }
                session.commit();
            } catch (RuntimeException ex) {
                session.rollback();
                throw ex;
            }
        }
        return definition;
    }

    @Override
    public Optional<WorkflowProcessDefinition> findLatestActive(long tenantId, String processKey) {
        if (processKey == null || processKey.isBlank()) {
            return Optional.empty();
        }
        String cleanKey = processKey.trim();
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            WorkflowDomainMapper mapper = session.getMapper(WorkflowDomainMapper.class);
            ProcessDefinitionRowEntity row = mapper.findLatestActiveProcessDefinition(tenantId, cleanKey);
            if (row == null && tenantId != 0L) {
                row = mapper.findLatestActiveProcessDefinition(0L, cleanKey);
            }
            return row == null ? Optional.empty() : Optional.of(fromRow(row));
        }
    }

    @Override
    public Optional<WorkflowProcessDefinition> findByKeyAndVersion(long tenantId, String processKey, int version) {
        if (processKey == null || processKey.isBlank() || version <= 0) {
            return Optional.empty();
        }
        String cleanKey = processKey.trim();
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            WorkflowDomainMapper mapper = session.getMapper(WorkflowDomainMapper.class);
            ProcessDefinitionRowEntity row = mapper.findProcessDefinitionByKeyAndVersion(tenantId, cleanKey, version);
            if (row == null && tenantId != 0L) {
                row = mapper.findProcessDefinitionByKeyAndVersion(0L, cleanKey, version);
            }
            return row == null ? Optional.empty() : Optional.of(fromRow(row));
        }
    }

    private static WorkflowProcessDefinition fromRow(ProcessDefinitionRowEntity row) {
        Set<String> allowedTypes = fromJson(row.getAllowedBusinessTypesJson());
        return new WorkflowProcessDefinition(
                row.getId(),
                row.getTenantId(),
                row.getProcessKey(),
                row.getVersion(),
                row.getDisplayName(),
                row.getBpmnResourcePath(),
                allowedTypes,
                Boolean.TRUE.equals(row.getActive()));
    }

    private static String toJson(Set<String> allowedTypes) {
        try {
            return MAPPER.writeValueAsString(new TreeSet<>(allowedTypes));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize allowedBusinessTypes", ex);
        }
    }

    private static Set<String> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return Set.of();
        }
        try {
            Set<String> parsed = MAPPER.readValue(json, STRING_SET_TYPE);
            return parsed == null ? Set.of() : parsed;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize allowedBusinessTypes", ex);
        }
    }
}
