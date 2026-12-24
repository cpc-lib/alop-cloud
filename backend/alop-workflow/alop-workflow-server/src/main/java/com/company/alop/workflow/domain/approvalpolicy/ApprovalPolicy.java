package com.company.alop.workflow.domain.approvalpolicy;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.workflow.api.enums.WorkflowProcessKey;
import com.company.alop.workflow.domain.model.CompactWorkflowVariables;
import com.company.alop.workflow.domain.model.WorkflowErrors;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Tenant-scoped approval policy aggregate selecting approver roles from compact workflow variables. */
public final class ApprovalPolicy {

    public static final List<String> DEFAULT_APPROVER_ROLES = List.of("TENANT_ADMIN");

    private final long id;
    private final long tenantId;
    private final String processKey;
    private final int version;
    private boolean active;
    private final List<ApprovalPolicyRule> rules;

    public ApprovalPolicy(
            long id,
            long tenantId,
            String processKey,
            int version,
            boolean active,
            List<ApprovalPolicyRule> rules) {
        if (id <= 0 || tenantId <= 0 || version <= 0) {
            throw new IllegalArgumentException("id, tenantId, and version must be positive");
        }
        if (WorkflowProcessKey.fromCode(processKey).isEmpty()) {
            throw new BusinessException(WorkflowErrors.INVALID_PROCESS_KEY);
        }
        this.id = id;
        this.tenantId = tenantId;
        this.processKey = processKey.trim();
        this.version = version;
        this.active = active;
        this.rules = List.copyOf(Objects.requireNonNull(rules, "rules must not be null"));
    }

    public long id() {
        return id;
    }

    public long tenantId() {
        return tenantId;
    }

    public String processKey() {
        return processKey;
    }

    public int version() {
        return version;
    }

    public boolean active() {
        return active;
    }

    public List<ApprovalPolicyRule> rules() {
        return rules;
    }

    public void deactivate() {
        this.active = false;
    }

    public void activate() {
        this.active = true;
    }

    /** Returns the first matching rule, if any, evaluated in declaration order. */
    public Optional<ApprovalPolicyRule> matchRule(CompactWorkflowVariables variables) {
        Objects.requireNonNull(variables, "variables must not be null");
        if (variables.tenantId() != this.tenantId) {
            throw new BusinessException(WorkflowErrors.TENANT_MISMATCH);
        }
        return rules.stream()
                .filter(rule -> rule.matches(
                        variables.amountLevel(),
                        variables.discountLevel(),
                        variables.creditLevel()))
                .findFirst();
    }

    public List<String> resolveApproverRoles(CompactWorkflowVariables variables) {
        return matchRule(variables)
                .map(ApprovalPolicyRule::approverRoles)
                .orElse(DEFAULT_APPROVER_ROLES);
    }
}
