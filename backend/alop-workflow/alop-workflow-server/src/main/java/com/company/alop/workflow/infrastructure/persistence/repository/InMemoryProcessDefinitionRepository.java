package com.company.alop.workflow.infrastructure.persistence.repository;

import com.company.alop.workflow.api.enums.WorkflowProcessKey;
import com.company.alop.workflow.domain.processdefinition.WorkflowProcessDefinition;
import com.company.alop.workflow.domain.repository.ProcessDefinitionRepository;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory {@link ProcessDefinitionRepository} with optional seeding of the 10
 * canonical V7.0 workflow definitions (tenantId {@code 0} represents platform defaults).
 */
public final class InMemoryProcessDefinitionRepository implements ProcessDefinitionRepository {

    private final Map<String, WorkflowProcessDefinition> store = new ConcurrentHashMap<>();

    @Override
    public WorkflowProcessDefinition save(WorkflowProcessDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        store.put(key(definition.tenantId(), definition.processKey(), definition.version()), definition);
        return definition;
    }

    @Override
    public Optional<WorkflowProcessDefinition> findLatestActive(long tenantId, String processKey) {
        if (processKey == null || processKey.isBlank()) {
            return Optional.empty();
        }
        String cleanKey = processKey.trim();
        Optional<WorkflowProcessDefinition> tenantSpecific = store.values().stream()
                .filter(d -> d.tenantId() == tenantId && d.active() && d.processKey().equals(cleanKey))
                .max(Comparator.comparingInt(WorkflowProcessDefinition::version));
        if (tenantSpecific.isPresent()) {
            return tenantSpecific;
        }
        return store.values().stream()
                .filter(d -> d.tenantId() == 0L && d.active() && d.processKey().equals(cleanKey))
                .max(Comparator.comparingInt(WorkflowProcessDefinition::version));
    }

    @Override
    public Optional<WorkflowProcessDefinition> findByKeyAndVersion(long tenantId, String processKey, int version) {
        if (processKey == null || processKey.isBlank() || version <= 0) {
            return Optional.empty();
        }
        String cleanKey = processKey.trim();
        WorkflowProcessDefinition exact = store.get(key(tenantId, cleanKey, version));
        if (exact != null) {
            return Optional.of(exact);
        }
        return Optional.ofNullable(store.get(key(0L, cleanKey, version)));
    }

    public static InMemoryProcessDefinitionRepository withCanonicalDefaults() {
        InMemoryProcessDefinitionRepository repo = new InMemoryProcessDefinitionRepository();
        long id = 1L;
        for (WorkflowProcessKey processKey : WorkflowProcessKey.values()) {
            repo.save(new WorkflowProcessDefinition(
                    id++,
                    0L,
                    processKey.code(),
                    1,
                    processKey.name(),
                    "processes/" + processKey.code() + ".bpmn20.xml",
                    Set.of(),
                    true));
        }
        return repo;
    }

    private static String key(long tenantId, String processKey, int version) {
        return tenantId + ":" + processKey + ":" + version;
    }
}
