package com.company.alop.workflow.api.dto;

/** Published DTO representing a projected human approval task. */
public record WorkflowTaskDto(
        long id,
        long tenantId,
        long instanceRecordId,
        String taskKey,
        String taskName,
        String assigneeRole,
        Long assigneeId,
        String status,
        String decision,
        String comment,
        int version) {}
