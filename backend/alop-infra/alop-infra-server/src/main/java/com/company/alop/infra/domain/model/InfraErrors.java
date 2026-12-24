package com.company.alop.infra.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

/** Stable business error definitions for {@code alop-infra} domain invariants. */
public final class InfraErrors {

    public static final ErrorDefinition INTEGRATION_TASK_NOT_FOUND =
            new ErrorDefinition("INTEGRATION_TASK_NOT_FOUND", 404, false, "Integration task not found");
    public static final ErrorDefinition INTEGRATION_TASK_INVALID_TRANSITION =
            new ErrorDefinition("INTEGRATION_TASK_INVALID_TRANSITION", 409, false, "Invalid integration task state transition");
    public static final ErrorDefinition INTEGRATION_TASK_RETRY_EXHAUSTED =
            new ErrorDefinition("INTEGRATION_TASK_RETRY_EXHAUSTED", 409, false, "Integration task retry attempts exhausted");
    public static final ErrorDefinition AUDIT_IMMUTABLE_VIOLATION =
            new ErrorDefinition("AUDIT_IMMUTABLE_VIOLATION", 409, false, "Immutable audit entry cannot be modified or deleted");
    public static final ErrorDefinition SECRET_REF_PLAINTEXT_REJECTED =
            new ErrorDefinition("SECRET_REF_PLAINTEXT_REJECTED", 400, false, "Secret reference must be an opaque vault:// or kms:// URI");
    public static final ErrorDefinition SECRET_REF_INVALID_STATE =
            new ErrorDefinition("SECRET_REF_INVALID_STATE", 409, false, "Secret reference state does not allow this operation");
    public static final ErrorDefinition CONFIG_VERSION_CONFLICT =
            new ErrorDefinition("CONFIG_VERSION_CONFLICT", 409, true, "Configuration entry version conflict");
    public static final ErrorDefinition CONFIG_INVALID_VALUE =
            new ErrorDefinition("CONFIG_INVALID_VALUE", 400, false, "Configuration value does not match declared value type");
    public static final ErrorDefinition JOB_META_INVALID_CRON =
            new ErrorDefinition("JOB_META_INVALID_CRON", 400, false, "Invalid cron expression for job metadata");
    public static final ErrorDefinition JOB_META_INVALID_TRANSITION =
            new ErrorDefinition("JOB_META_INVALID_TRANSITION", 409, false, "Invalid job metadata state transition");
    public static final ErrorDefinition INFRA_TENANT_MISMATCH =
            new ErrorDefinition("INFRA_TENANT_MISMATCH", 403, false, "Tenant scope mismatch for infrastructure resource");

    private InfraErrors() {
    }
}
