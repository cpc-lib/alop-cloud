package com.company.alop.workflow.api.dto;

/** Published DTO representing a workflow business process instance link. */
public record WorkflowInstanceDto(
        long id,
        long tenantId,
        String instanceId,
        String processKey,
        int processVersion,
        String businessType,
        long businessId,
        long starterId,
        String status,
        int version) {}
