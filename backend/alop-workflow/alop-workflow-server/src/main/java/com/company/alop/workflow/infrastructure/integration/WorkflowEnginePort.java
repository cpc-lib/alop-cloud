package com.company.alop.workflow.infrastructure.integration;

import com.company.alop.workflow.domain.model.CompactWorkflowVariables;

/**
 * Port abstracting the underlying BPMN human-task engine (e.g. Flowable).
 * Business state and truth remain exclusively in the workflow domain tables.
 */
public interface WorkflowEnginePort {

    String startEngineProcess(String processKey, int processVersion, String businessKey, CompactWorkflowVariables variables);

    void completeEngineTask(String engineInstanceId, String taskKey, String decision);

    void cancelEngineProcess(String engineInstanceId, String reason);
}
