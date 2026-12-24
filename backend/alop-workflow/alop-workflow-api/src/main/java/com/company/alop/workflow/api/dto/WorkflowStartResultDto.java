package com.company.alop.workflow.api.dto;

/** Combined response returned when a new workflow instance and initial task are started. */
public record WorkflowStartResultDto(
        WorkflowInstanceDto instance,
        WorkflowTaskDto initialTask) {}
