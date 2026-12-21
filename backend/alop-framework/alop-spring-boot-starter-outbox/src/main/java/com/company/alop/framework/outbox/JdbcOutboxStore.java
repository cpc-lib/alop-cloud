package com.company.alop.framework.outbox;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.common.tenant.TenantContext;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/**
 * Durable Outbox persistence using frozen V7.0 mq_outbox/integration_task tables via
 * MyBatis-Plus + XML mappers.
 * All methods require a caller-owned JDBC transaction. This class never commits.
 * Only trusted internal publisher workers may call claim/complete/retry/dead methods.
 */
public final class JdbcOutboxStore {
    public record Claim(long id, long tenantId, String eventId, String eventType,
            String eventVersion, String payloadJson, int retryCount, String claimToken) {}

    @FunctionalInterface
    private interface ClaimTransition {
        int apply(OutboxMapper mapper, Claim claim) throws SQLException;
    }

    public void enqueue(Connection connection, TenantContext context, OutboxEvent event) throws SQLException {
        transaction(connection);
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(event, "event");
        context.requireTenant(event.tenantId());
        insert(connection, event);
    }

    /**
     * Enqueue an event for a trusted background operation without fabricating tenant membership.
     * The caller still owns the explicit transaction and must commit it.
     */
    public void enqueue(Connection connection, InternalEventContext context, String expectedService,
            OutboxEvent event) throws SQLException {
        transaction(connection);
        Objects.requireNonNull(context, "context");
        context.requireService(expectedService);
        insert(connection, event);
    }

    private static void insert(Connection connection, OutboxEvent event) throws SQLException {
        Objects.requireNonNull(event, "event");
        if (event.tenantId() <= 0) {
            throw new IllegalArgumentException("Outbox event tenant ID must be positive");
        }
        OutboxMapperSupport.onConnection(connection, mapper -> {
            mapper.insertOutbox(event.id(), event.tenantId(), event.eventId(),
                    event.aggregateType(), event.aggregateId(), event.aggregateVersion(),
                    event.eventType(), event.eventVersion(), event.payloadJson());
            return null;
        });
    }

    /**
     * Claim a batch using optimistic lease CAS (zero pessimistic locks).
     * Lease expiry allows recovery after a publisher crashes.
     * Commit the claim transaction before contacting RabbitMQ; only markPublished
     * after a positive publisher confirm. Redelivery is expected (at-least-once).
     */
    public List<Claim> claim(Connection connection, String token, int limit, int leaseSeconds)
            throws SQLException {
        transaction(connection);
        requireToken(token);
        if (token.length() > 90) throw new IllegalArgumentException("Worker label too long");
        // A fresh fencing token per batch is mandatory, even when the same worker retries.
        String claimToken = token + ":" + java.util.UUID.randomUUID();
        if (limit < 1 || limit > 500 || leaseSeconds < 1 || leaseSeconds > 3600) {
            throw new IllegalArgumentException("Invalid claim batch or lease");
        }
        return OutboxMapperSupport.onConnection(connection, mapper -> {
            List<OutboxClaimRow> candidates = mapper.selectClaimCandidates(limit);
            if (candidates == null || candidates.isEmpty()) {
                return List.of();
            }
            List<Claim> won = new java.util.ArrayList<>(candidates.size());
            for (OutboxClaimRow candidate : candidates) {
                if (mapper.claimOutbox(candidate.getId(), claimToken, leaseSeconds) == 1) {
                    won.add(new Claim(
                            candidate.getId(),
                            candidate.getTenantId(),
                            candidate.getEventId(),
                            candidate.getEventType(),
                            candidate.getEventVersion(),
                            candidate.getPayloadJson(),
                            candidate.getRetryCount() == null ? 0 : candidate.getRetryCount(),
                            claimToken));
                }
            }
            return List.copyOf(won);
        });
    }

    public void markPublished(Connection connection, Claim claim) throws SQLException {
        transaction(connection);
        transition(connection, claim,
                (mapper, c) -> mapper.markPublished(c.id(), c.tenantId(), c.claimToken()));
    }

    /** Schedule a bounded retry. The caller must explicitly transition to DEAD after exhaustion. */
    public void scheduleRetry(Connection connection, Claim claim, int delaySeconds) throws SQLException {
        transaction(connection);
        if (delaySeconds < 1 || delaySeconds > 86400) {
            throw new IllegalArgumentException("Retry delay must be between 1 and 86400 seconds");
        }
        transition(connection, claim, (mapper, c) ->
                mapper.scheduleRetry(c.id(), c.tenantId(), c.claimToken(), delaySeconds));
    }

    /**
     * Exhausted delivery must remain visible and actionable.
     * Creates IntegrationTask in the same transaction as the DEAD transition.
     */
    public void markDead(Connection connection, Claim claim, long taskId,
            String errorCode, String message) throws SQLException {
        transaction(connection);
        if (taskId <= 0 || errorCode == null || errorCode.isBlank() ||
                errorCode.length() > 128 || message == null || message.isBlank()) {
            throw new IllegalArgumentException("Invalid failure task or diagnostic");
        }
        java.sql.Savepoint savepoint = connection.setSavepoint();
        try {
            transition(connection, claim,
                    (mapper, c) -> mapper.markDead(c.id(), c.tenantId(), c.claimToken()));
            OutboxMapperSupport.onConnection(connection, mapper -> {
                mapper.insertFailureTask(taskId, claim.tenantId(), claim.eventId(),
                        claim.retryCount() + 1, errorCode, message);
                return null;
            });
            connection.releaseSavepoint(savepoint);
        } catch (SQLException | RuntimeException failure) {
            // Do not leave a DEAD event without a durable IntegrationTask.
            try {
                connection.rollback(savepoint);
            } catch (SQLException | RuntimeException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }

    private static void transition(Connection connection, Claim claim, ClaimTransition transition)
            throws SQLException {
        Objects.requireNonNull(claim, "claim");
        requireToken(claim.claimToken());
        int updated = OutboxMapperSupport.onConnection(
                connection, mapper -> transition.apply(mapper, claim));
        if (updated != 1) {
            throw new SQLException("Outbox claim expired or already finalized: " + claim.id());
        }
    }

    private static void requireToken(String token) {
        if (token == null || token.isBlank() || token.length() > 128) {
            throw new IllegalArgumentException("Claim token required (max 128)");
        }
    }

    private static void transaction(Connection connection) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        if (connection.getAutoCommit()) {
            throw new IllegalStateException("Outbox operations require an explicit local transaction");
        }
    }
}
