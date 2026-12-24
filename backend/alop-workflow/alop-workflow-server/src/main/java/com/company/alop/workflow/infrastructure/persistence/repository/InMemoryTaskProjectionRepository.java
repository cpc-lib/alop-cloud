package com.company.alop.workflow.infrastructure.persistence.repository;

import com.company.alop.workflow.domain.repository.TaskProjectionRepository;
import com.company.alop.workflow.domain.specification.TaskFilterSpecification;
import com.company.alop.workflow.domain.taskprojection.TaskProjection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe tenant-isolated in-memory {@link TaskProjectionRepository}. */
public final class InMemoryTaskProjectionRepository implements TaskProjectionRepository {

    private final Map<Long, TaskProjection> store = new ConcurrentHashMap<>();

    @Override
    public TaskProjection save(TaskProjection task) {
        Objects.requireNonNull(task, "task must not be null");
        store.put(task.id(), task);
        return task;
    }

    @Override
    public Optional<TaskProjection> findById(long tenantId, long taskId) {
        TaskProjection task = store.get(taskId);
        if (task == null || task.tenantId() != tenantId) {
            return Optional.empty();
        }
        return Optional.of(task);
    }

    @Override
    public List<TaskProjection> findByFilter(TaskFilterSpecification filter) {
        Objects.requireNonNull(filter, "filter must not be null");
        return store.values().stream()
                .filter(filter::matches)
                .sorted(Comparator.comparingLong(TaskProjection::id))
                .toList();
    }

    @Override
    public List<TaskProjection> listPendingByTenant(long tenantId) {
        return findByFilter(TaskFilterSpecification.pendingForTenant(tenantId));
    }
}
