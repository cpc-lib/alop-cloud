package com.company.alop.workflow.interfaces.mq;

import com.company.alop.workflow.application.command.CancelWorkflowCommand;
import com.company.alop.workflow.application.command.StartWorkflowCommand;
import com.company.alop.workflow.application.saga.WorkflowApprovalSaga;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Idempotent MQ consumer entry point for workflow lifecycle commands.
 * Deduplicates by {@code eventId + ":" + consumerGroup} per V7.0 platform-integration rules.
 */
public final class WorkflowEventConsumer {

    private final WorkflowApprovalSaga saga;
    private final String consumerGroup;
    private final Set<String> processedKeys = ConcurrentHashMap.newKeySet();

    public WorkflowEventConsumer(WorkflowApprovalSaga saga, String consumerGroup) {
        this.saga = Objects.requireNonNull(saga, "saga must not be null");
        if (consumerGroup == null || consumerGroup.isBlank()) {
            throw new IllegalArgumentException("consumerGroup must not be blank");
        }
        this.consumerGroup = consumerGroup.trim();
    }

    /** Returns {@code true} if processed, {@code false} if skipped as duplicate. */
    public boolean onStartRequested(String eventId, StartWorkflowCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        String dedupKey = dedupKey(eventId);
        if (!processedKeys.add(dedupKey)) {
            return false;
        }
        try {
            saga.start(command);
            return true;
        } catch (RuntimeException ex) {
            processedKeys.remove(dedupKey);
            throw ex;
        }
    }

    /** Returns {@code true} if processed, {@code false} if skipped as duplicate. */
    public boolean onCancelRequested(String eventId, CancelWorkflowCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        String dedupKey = dedupKey(eventId);
        if (!processedKeys.add(dedupKey)) {
            return false;
        }
        try {
            saga.cancel(command);
            return true;
        } catch (RuntimeException ex) {
            processedKeys.remove(dedupKey);
            throw ex;
        }
    }

    private String dedupKey(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        return eventId.trim() + ":" + consumerGroup;
    }
}
