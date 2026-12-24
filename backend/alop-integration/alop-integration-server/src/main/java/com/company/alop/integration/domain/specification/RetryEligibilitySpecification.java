package com.company.alop.integration.domain.specification;

import com.company.alop.integration.api.enums.IntegrationTaskStatus;
import com.company.alop.integration.domain.integrationtask.IntegrationTask;

/** Determines whether an IntegrationTask is eligible for an automated retry attempt. */
public final class RetryEligibilitySpecification {

    private final int maxRetryCount;

    public RetryEligibilitySpecification(int maxRetryCount) {
        if (maxRetryCount <= 0) {
            throw new IllegalArgumentException("maxRetryCount must be positive");
        }
        this.maxRetryCount = maxRetryCount;
    }

    public boolean isSatisfiedBy(IntegrationTask task) {
        if (task == null) {
            return false;
        }
        IntegrationTaskStatus status = task.status();
        return (status == IntegrationTaskStatus.OPEN || status == IntegrationTaskStatus.WAITING_MANUAL)
                && task.retryCount() < maxRetryCount;
    }

    public int maxRetryCount() {
        return maxRetryCount;
    }
}
