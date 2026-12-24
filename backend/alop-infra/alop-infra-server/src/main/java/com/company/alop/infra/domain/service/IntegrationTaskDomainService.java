package com.company.alop.infra.domain.service;

import com.company.alop.infra.domain.integrationtask.IntegrationTask;
import com.company.alop.infra.domain.policy.RetryBackoffPolicy;
import com.company.alop.infra.domain.specification.IntegrationTaskRetryableSpecification;
import java.time.Instant;
import java.util.Objects;

/**
 * Pure domain service coordinating retry scheduling, backoff calculation,
 * and automatic escalation to {@code WAITING_MANUAL}.
 */
public class IntegrationTaskDomainService {

    private final RetryBackoffPolicy backoffPolicy;

    public IntegrationTaskDomainService(RetryBackoffPolicy backoffPolicy) {
        this.backoffPolicy = Objects.requireNonNull(backoffPolicy, "backoffPolicy must not be null");
    }

    public boolean canAutoRetry(IntegrationTask task, Instant now) {
        return IntegrationTaskRetryableSpecification.isEligibleForAutoRetry(task, now);
    }

    public void triggerRetry(IntegrationTask task, Instant now) {
        Objects.requireNonNull(task, "task must not be null");
        task.retry(backoffPolicy, now);
    }

    public void handleRetryFailure(IntegrationTask task, String errorCode, String errorMessage, Instant now) {
        Objects.requireNonNull(task, "task must not be null");
        task.markManualRequired(errorCode, errorMessage, now);
    }

    public RetryBackoffPolicy backoffPolicy() {
        return backoffPolicy;
    }
}
