package com.company.alop.workflow.application.command;

/** Command to start a new workflow approval process link and initial human task. */
public record StartWorkflowCommand(
        long tenantId,
        long starterId,
        String processKey,
        int processVersion,
        String businessType,
        long businessId,
        String amountLevel,
        String discountLevel,
        String creditLevel) {

    public StartWorkflowCommand {
        if (tenantId <= 0 || starterId <= 0 || businessId <= 0) {
            throw new IllegalArgumentException("tenantId, starterId, and businessId must be positive");
        }
        if (processKey == null || processKey.isBlank()) {
            throw new IllegalArgumentException("processKey must not be blank");
        }
        if (businessType == null || businessType.isBlank()) {
            throw new IllegalArgumentException("businessType must not be blank");
        }
        processKey = processKey.trim();
        businessType = businessType.trim();
        if (processVersion <= 0) {
            processVersion = 1;
        }
    }
}
