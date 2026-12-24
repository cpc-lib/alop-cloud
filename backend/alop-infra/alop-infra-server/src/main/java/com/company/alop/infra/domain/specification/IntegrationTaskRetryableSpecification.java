package com.company.alop.infra.domain.specification;

import com.company.alop.infra.api.enums.IntegrationTaskStatus;
import com.company.alop.infra.domain.integrationtask.IntegrationTask;
import java.time.Instant;
import java.util.Objects;

/** Checks whether an {@link IntegrationTask} is eligible for automatic retry at {@code now}. */
public final class IntegrationTaskRetryableSpecification {

    private IntegrationTaskRetryableSpecification() {
    }

    public static boolean isEligibleForAutoRetry(IntegrationTask task, Instant now) {
        Objects.requireNonNull(task, "task must not be null");
        Objects.requireNonNull(now, "now must not be null");
        if (task.status() != IntegrationTaskStatus.OPEN) {
            return false;
        }
        if (task.retryCount() >= task.maxRetries()) {
            return false;
        }
        Instant nextRetryAt = task.nextRetryAt();
        return nextRetryAt == null || !nextRetryAt.isAfter(now);
    }
}
