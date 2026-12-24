package com.company.alop.workflow.application.command;

import java.util.Set;

/** Command to register a new version of a workflow process definition. */
public record RegisterProcessDefinitionCommand(
        long tenantId,
        String processKey,
        int version,
        String displayName,
        String bpmnResourcePath,
        Set<String> allowedBusinessTypes) {

    public RegisterProcessDefinitionCommand {
        if (tenantId < 0 || version <= 0) {
            throw new IllegalArgumentException("tenantId must be non-negative and version must be positive");
        }
        if (processKey == null || processKey.isBlank()) {
            throw new IllegalArgumentException("processKey must not be blank");
        }
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        if (bpmnResourcePath == null || bpmnResourcePath.isBlank()) {
            throw new IllegalArgumentException("bpmnResourcePath must not be blank");
        }
        allowedBusinessTypes = allowedBusinessTypes == null ? Set.of() : Set.copyOf(allowedBusinessTypes);
    }
}
