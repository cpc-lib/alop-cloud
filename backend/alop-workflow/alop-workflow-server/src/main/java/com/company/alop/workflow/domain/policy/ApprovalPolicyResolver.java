package com.company.alop.workflow.domain.policy;

import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import com.company.alop.workflow.domain.model.CompactWorkflowVariables;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Resolves the required approver role chain from an active {@link ApprovalPolicy} or defaults. */
public final class ApprovalPolicyResolver {

    public List<String> resolveRoles(Optional<ApprovalPolicy> policy, CompactWorkflowVariables variables) {
        Objects.requireNonNull(policy, "policy must not be null");
        Objects.requireNonNull(variables, "variables must not be null");
        return policy
                .filter(ApprovalPolicy::active)
                .map(p -> p.resolveApproverRoles(variables))
                .orElse(ApprovalPolicy.DEFAULT_APPROVER_ROLES);
    }

    public String resolveInitialRole(Optional<ApprovalPolicy> policy, CompactWorkflowVariables variables) {
        return resolveRoles(policy, variables).get(0);
    }
}
