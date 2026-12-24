package com.company.alop.workflow.api.dto;

/** Request payload for completing a workflow approval task with optimistic version CAS. */
public record CompleteTaskRequest(
        long taskId,
        String decision,
        String comment,
        int expectedVersion) {}
