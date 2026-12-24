package com.company.alop.workflow.domain.repository;

import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import java.util.Optional;

/** Repository port for tenant-scoped {@link ApprovalPolicy} aggregates. */
public interface ApprovalPolicyRepository {

    ApprovalPolicy save(ApprovalPolicy policy);

    Optional<ApprovalPolicy> findActiveByProcessKey(long tenantId, String processKey);
}
