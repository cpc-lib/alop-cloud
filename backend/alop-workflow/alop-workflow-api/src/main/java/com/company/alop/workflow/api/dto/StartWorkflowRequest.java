package com.company.alop.workflow.api.dto;

/** Request payload for starting a workflow approval instance. */
public record StartWorkflowRequest(
        String processKey,
        int processVersion,
        String businessType,
        long businessId,
        String amountLevel,
        String discountLevel,
        String creditLevel) {}
