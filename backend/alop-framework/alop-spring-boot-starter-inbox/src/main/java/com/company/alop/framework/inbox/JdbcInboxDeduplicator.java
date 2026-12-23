package com.company.alop.framework.inbox;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.common.tenant.TenantContext;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.Objects;

/**
 * Inbox guard for at-least-once consumers backed by MyBatis-Plus + XML mappers.
 * Persist the inbox row AND all business effects using the exact SAME Connection.
 * The caller must COMMIT before acknowledging the broker delivery.
 */
public final class JdbcInboxDeduplicator {
    @FunctionalInterface public interface SqlEffect {
        void apply(Connection connection) throws SQLException;
    }
    private final SnowflakeIdGenerator ids;
    public JdbcInboxDeduplicator(SnowflakeIdGenerator ids) {
        this.ids = Objects.requireNonNull(ids, "ids");
    }

    /**
     * @return true when this delivery caused new business effects, false if already completed
     */
    public boolean consume(Connection connection, TenantContext context, long eventTenantId,
            String consumerGroup, String eventId, Long aggregateVersion, SqlEffect effect)
            throws SQLException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(effect, "effect");
        context.requireTenant(eventTenantId);
        return consume(connection, eventTenantId, consumerGroup, eventId, aggregateVersion, effect);
    }

    /**
     * Consume an event for a trusted background operation without fabricating tenant membership.
     * Inbox state and the supplied effect still share the caller-owned transaction.
     */
    public boolean consume(Connection connection, InternalEventContext context, String expectedService,
            long eventTenantId, String consumerGroup, String eventId, Long aggregateVersion,
            SqlEffect effect) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(context, "context");
        context.requireService(expectedService);
        Objects.requireNonNull(effect, "effect");
        requireTenantId(eventTenantId);
        return consume(connection, eventTenantId, consumerGroup, eventId, aggregateVersion, effect);
    }

    private boolean consume(Connection connection, long eventTenantId, String consumerGroup,
            String eventId, Long aggregateVersion, SqlEffect effect) throws SQLException {
        if (connection.getAutoCommit()) throw new IllegalStateException("Inbox requires an explicit transaction");
        require(consumerGroup, 128, "consumerGroup");
        require(eventId, 64, "eventId");
        if (aggregateVersion != null && aggregateVersion < 0) {
            throw new IllegalArgumentException("Invalid aggregate version");
        }

        Savepoint savepoint = connection.setSavepoint();
        try {
            try {
                InboxMapperSupport.onConnection(connection, mapper -> {
                    mapper.insertInbox(ids.nextId(), eventTenantId, consumerGroup, eventId, aggregateVersion);
                    return null;
                });
            } catch (SQLException failure) {
                // MySQL duplicate-key 1062 (H2 test profile: SQLState 23505) may be from either
                // the PK or the Inbox unique key. Never treat an unrelated Snowflake ID
                // collision as successful deduplication.
                boolean duplicateKey = failure.getErrorCode() == 1062
                        || "23505".equals(failure.getSQLState());
                if (!duplicateKey || failure.getSuppressed().length > 0) throw failure;
                boolean processed;
                try {
                    String status = InboxMapperSupport.onConnection(connection,
                            mapper -> mapper.selectInboxStatus(eventTenantId, consumerGroup, eventId));
                    processed = "PROCESSED".equals(status);
                } catch (SQLException | RuntimeException lookupFailure) {
                    failure.addSuppressed(lookupFailure);
                    throw failure;
                }
                if (processed) {
                    connection.releaseSavepoint(savepoint);
                    return false;
                }
                throw failure;
            }

            effect.apply(connection);
            int updated = InboxMapperSupport.onConnection(connection,
                    mapper -> mapper.markProcessed(eventTenantId, consumerGroup, eventId));
            if (updated != 1) {
                throw new SQLException("Inbox completion state was lost");
            }
            connection.releaseSavepoint(savepoint);
            return true;
        } catch (SQLException | RuntimeException exception) {
            // Protect from accidental partial commits if the application catches an exception.
            try {
                connection.rollback(savepoint);
            } catch (SQLException | RuntimeException rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        }
    }

    private static void require(String value, int length, String name) {
        if (value == null || value.isBlank() || value.length() > length) {
            throw new IllegalArgumentException("Invalid " + name);
        }
    }

    private static void requireTenantId(long tenantId) {
        if (tenantId <= 0) throw new IllegalArgumentException("Inbox event tenant ID must be positive");
    }
}
