package com.company.alop.infra.interfaces.mq;

import com.company.alop.infra.application.command.CreateIntegrationTaskCommand;
import com.company.alop.infra.application.saga.IntegrationRecoverySaga;
import com.company.alop.infra.domain.integrationtask.IntegrationTask;
import java.util.Objects;

/**
 * Listener adapter converting dead-letter / failed integration event payloads into
 * visible {@link IntegrationTask} records (enforcing the "no silent DLQ" invariant).
 */
public class IntegrationFailureEventListener {

    private final IntegrationRecoverySaga recoverySaga;

    public IntegrationFailureEventListener(IntegrationRecoverySaga recoverySaga) {
        this.recoverySaga = Objects.requireNonNull(recoverySaga, "recoverySaga must not be null");
    }

    public record FailedIntegrationMessage(
            long tenantId,
            long actorId,
            String taskType,
            String businessRef,
            int maxRetries,
            String errorCode,
            String errorMessage,
            Long ownerId,
            String traceId) {
    }

    public IntegrationTask onFailure(FailedIntegrationMessage message) {
        Objects.requireNonNull(message, "message must not be null");
        return recoverySaga.createTask(new CreateIntegrationTaskCommand(
                message.tenantId(),
                message.actorId(),
                message.taskType(),
                message.businessRef(),
                message.maxRetries(),
                message.errorCode(),
                message.errorMessage(),
                message.ownerId(),
                message.traceId()));
    }
}
