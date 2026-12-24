package com.company.alop.workflow.domain.repository;

import com.company.alop.workflow.domain.processdefinition.WorkflowProcessDefinition;
import java.util.Optional;

/** Repository port for versioned {@link WorkflowProcessDefinition} records. */
public interface ProcessDefinitionRepository {

    WorkflowProcessDefinition save(WorkflowProcessDefinition definition);

    Optional<WorkflowProcessDefinition> findLatestActive(long tenantId, String processKey);

    Optional<WorkflowProcessDefinition> findByKeyAndVersion(long tenantId, String processKey, int version);
}
