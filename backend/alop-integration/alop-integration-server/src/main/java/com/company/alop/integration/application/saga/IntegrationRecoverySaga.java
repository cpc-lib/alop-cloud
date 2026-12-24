package com.company.alop.integration.application.saga;

import com.company.alop.integration.domain.integrationtask.IntegrationTask;
import com.company.alop.integration.domain.specification.RetryEligibilitySpecification;
import java.time.Instant;
import java.util.Objects;

/**
 * Deterministic recovery saga for failed integration tasks:
 * retries eligible tasks and escalates exhausted or non-retryable failures to WAITING_MANUAL.
 */
public class IntegrationRecoverySaga {

    public enum RecoveryAction {
        RETRIED,
        ESCALATED_TO_MANUAL,
        NO_ACTION
    }

    private final RetryEligibilitySpecification retryEligibility;

    public IntegrationRecoverySaga(RetryEligibilitySpecification retryEligibility) {
        this.retryEligibility = Objects.requireNonNull(retryEligibility, "retryEligibility");
    }

    public RecoveryAction handleFailure(
            IntegrationTask task,
            long operatorId,
            String errorCode,
            String errorMessage,
            Instant now) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(now, "now");
        if (retryEligibility.isSatisfiedBy(task)) {
            task.retry(operatorId, now);
            return RecoveryAction.RETRIED;
        }
        return switch (task.status()) {
            case RETRYING -> {
                task.markManualRequired(errorCode, errorMessage, now);
                yield RecoveryAction.ESCALATED_TO_MANUAL;
            }
            default -> RecoveryAction.NO_ACTION;
        };
    }
}
