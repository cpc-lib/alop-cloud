package cc.ivera.alop.workflow.domain.repository;

import cc.ivera.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import java.util.Optional;

/** Repository port for tenant-scoped {@link ApprovalPolicy} aggregates. */
public interface ApprovalPolicyRepository {

    ApprovalPolicy save(ApprovalPolicy policy);

    Optional<ApprovalPolicy> findActiveByProcessKey(long tenantId, String processKey);
}
