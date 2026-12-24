package com.company.alop.workflow.infrastructure.persistence.repository;

import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import com.company.alop.workflow.domain.repository.ApprovalPolicyRepository;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe tenant-isolated in-memory {@link ApprovalPolicyRepository}. */
public final class InMemoryApprovalPolicyRepository implements ApprovalPolicyRepository {

    private final Map<Long, ApprovalPolicy> store = new ConcurrentHashMap<>();

    @Override
    public ApprovalPolicy save(ApprovalPolicy policy) {
        Objects.requireNonNull(policy, "policy must not be null");
        store.put(policy.id(), policy);
        return policy;
    }

    @Override
    public Optional<ApprovalPolicy> findActiveByProcessKey(long tenantId, String processKey) {
        if (processKey == null || processKey.isBlank()) {
            return Optional.empty();
        }
        String key = processKey.trim();
        return store.values().stream()
                .filter(p -> p.tenantId() == tenantId && p.active() && p.processKey().equals(key))
                .max(Comparator.comparingInt(ApprovalPolicy::version));
    }
}
