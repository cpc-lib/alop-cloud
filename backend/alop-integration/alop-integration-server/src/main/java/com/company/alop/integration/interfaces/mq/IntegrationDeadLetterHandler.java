package com.company.alop.integration.interfaces.mq;

import com.company.alop.integration.domain.integrationtask.IntegrationTask;
import com.company.alop.integration.domain.repository.IntegrationTaskRepository;
import com.company.alop.integration.infrastructure.mq.IntegrationEventEnvelope;
import java.time.Clock;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Dead-letter message handler enforcing the {@code no silent DLQ} invariant from platform-integration SPEC:
 * every dead-lettered event materializes a visible {@link IntegrationTask} in {@code OPEN} state.
 */
public class IntegrationDeadLetterHandler {

    private final IntegrationTaskRepository taskRepository;
    private final LongSupplier idGenerator;
    private final Clock clock;

    public IntegrationDeadLetterHandler(
            IntegrationTaskRepository taskRepository,
            LongSupplier idGenerator,
            Clock clock) {
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public IntegrationTask recordDeadLetter(IntegrationEventEnvelope envelope, String reason) {
        Objects.requireNonNull(envelope, "envelope");
        IntegrationTask task = IntegrationTask.open(
                idGenerator.getAsLong(),
                envelope.tenantId(),
                "DLQ_RECOVERY",
                envelope.eventType(),
                null,
                envelope.eventId(),
                clock.instant());
        taskRepository.save(task);
        return task;
    }
}
