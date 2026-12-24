package com.company.alop.workflow.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

/** Stable domain error definitions for {@code alop-workflow}. */
public final class WorkflowErrors {

    public static final ErrorDefinition INVALID_PROCESS_KEY = new ErrorDefinition(
            "WORKFLOW_INVALID_PROCESS_KEY", 400, false, "Unsupported workflow process key");

    public static final ErrorDefinition INVALID_STATE_TRANSITION = new ErrorDefinition(
            "WORKFLOW_INVALID_STATE_TRANSITION", 409, false, "Invalid workflow state transition");

    public static final ErrorDefinition INVALID_DECISION = new ErrorDefinition(
            "WORKFLOW_INVALID_DECISION", 400, false, "Unsupported approval decision");

    public static final ErrorDefinition INVALID_VARIABLES = new ErrorDefinition(
            "WORKFLOW_INVALID_VARIABLES", 400, false, "Invalid or oversized compact workflow variables");

    public static final ErrorDefinition DEFINITION_NOT_FOUND = new ErrorDefinition(
            "WORKFLOW_DEFINITION_NOT_FOUND", 404, false, "Workflow process definition not found");

    public static final ErrorDefinition POLICY_NOT_FOUND = new ErrorDefinition(
            "WORKFLOW_POLICY_NOT_FOUND", 404, false, "Workflow approval policy not found");

    public static final ErrorDefinition TASK_NOT_FOUND = new ErrorDefinition(
            "WORKFLOW_TASK_NOT_FOUND", 404, false, "Workflow task not found");

    public static final ErrorDefinition LINK_NOT_FOUND = new ErrorDefinition(
            "WORKFLOW_LINK_NOT_FOUND", 404, false, "Business process link not found");

    public static final ErrorDefinition TENANT_MISMATCH = new ErrorDefinition(
            "WORKFLOW_TENANT_MISMATCH", 403, false, "Cross-tenant workflow access is forbidden");

    private WorkflowErrors() {}
}
