package com.company.alop.workflow.domain.repository;

import com.company.alop.workflow.domain.specification.TaskFilterSpecification;
import com.company.alop.workflow.domain.taskprojection.TaskProjection;
import java.util.List;
import java.util.Optional;

/** Repository port for {@link TaskProjection} read/write models. */
public interface TaskProjectionRepository {

    TaskProjection save(TaskProjection task);

    Optional<TaskProjection> findById(long tenantId, long taskId);

    List<TaskProjection> findByFilter(TaskFilterSpecification filter);

    List<TaskProjection> listPendingByTenant(long tenantId);
}
