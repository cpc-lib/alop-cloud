package com.company.alop.tenant.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.tenant.application.error.TenantCreateErrors;
import com.company.alop.tenant.application.error.TenantLifecycleErrors;
import com.company.alop.tenant.application.port.TenantLifecycleEventPublisher;
import com.company.alop.tenant.application.port.TenantLifecycleRepository;
import com.company.alop.tenant.application.port.TenantTerminationReadinessPort;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import com.company.alop.tenant.domain.tenant.TenantTerminationReadiness;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * Two-phase lock-free optimistic-CAS orchestration for Tenant lifecycle transitions:
 * Phase 1 performs a plain snapshot read and out-of-transaction domain/readiness checks;
 * Phase 2 runs a short local JDBC transaction executing a conditional CAS UPDATE plus
 * atomic Outbox enqueue. Never uses SELECT ... FOR UPDATE.
 */
public final class TenantLifecycleService {
    public static final int MAX_REASON_LENGTH = 512;

    private final DataSource dataSource;
    private final TenantLifecycleRepository repository;
    private final TenantLifecycleEventPublisher eventPublisher;
    private final TenantTerminationReadinessPort readinessPort;
    private final JdbcAuditLogWriter auditLogWriter;

    public TenantLifecycleService(DataSource dataSource,
            TenantLifecycleRepository repository,
            TenantLifecycleEventPublisher eventPublisher,
            TenantTerminationReadinessPort readinessPort) {
        this(dataSource, repository, eventPublisher, readinessPort, null);
    }

    public TenantLifecycleService(DataSource dataSource,
            TenantLifecycleRepository repository,
            TenantLifecycleEventPublisher eventPublisher,
            TenantTerminationReadinessPort readinessPort,
            JdbcAuditLogWriter auditLogWriter) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher");
        this.readinessPort = Objects.requireNonNull(readinessPort, "readinessPort");
        this.auditLogWriter = auditLogWriter;
    }

    public TenantLifecycleResult suspend(long tenantId, long actorUserId, String reason, String traceId)
            throws SQLException {
        return transition(tenantId, actorUserId, reason, traceId, Tenant::suspend);
    }

    public TenantLifecycleResult resume(long tenantId, long actorUserId, String reason, String traceId)
            throws SQLException {
        return transition(tenantId, actorUserId, reason, traceId, Tenant::resume);
    }

    public TenantLifecycleResult requestTermination(long tenantId, long actorUserId, String reason, String traceId)
            throws SQLException {
        return transition(tenantId, actorUserId, reason, traceId, Tenant::requestTermination);
    }

    public TenantLifecycleResult finalizeTermination(long tenantId, long actorUserId, String reason, String traceId)
            throws SQLException {
        String normalizedReason = validateInputs(tenantId, actorUserId, reason, traceId);
        Tenant snapshot = loadSnapshotOutsideTx(tenantId);
        TenantStatus previousStatus = snapshot.status();
        long expectedVersion = snapshot.version();
        if (previousStatus != TenantStatus.TERMINATING) {
            throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
        }
        // External / cross-module closure checks execute completely outside any DB write transaction.
        TenantTerminationReadiness readiness = readinessPort.check(tenantId);
        snapshot.finalizeTermination(readiness);
        commitCasTransition(snapshot, previousStatus, expectedVersion, actorUserId, normalizedReason, traceId.trim());
        return new TenantLifecycleResult(snapshot.id(), snapshot.status(), snapshot.version());
    }

    private TenantLifecycleResult transition(long tenantId, long actorUserId, String reason, String traceId,
            DomainAction action) throws SQLException {
        String normalizedReason = validateInputs(tenantId, actorUserId, reason, traceId);
        Tenant snapshot = loadSnapshotOutsideTx(tenantId);
        TenantStatus previousStatus = snapshot.status();
        long expectedVersion = snapshot.version();
        action.apply(snapshot);
        commitCasTransition(snapshot, previousStatus, expectedVersion, actorUserId, normalizedReason, traceId.trim());
        return new TenantLifecycleResult(snapshot.id(), snapshot.status(), snapshot.version());
    }

    private Tenant loadSnapshotOutsideTx(long tenantId) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            if (!connection.getAutoCommit()) {
                connection.setAutoCommit(true);
            }
            return repository.findById(connection, tenantId)
                    .orElseThrow(() -> new BusinessException(TenantLifecycleErrors.TENANT_NOT_FOUND));
        }
    }

    private void commitCasTransition(Tenant updatedTenant, TenantStatus expectedStatus, long expectedVersion,
            long actorUserId, String normalizedReason, String traceId) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            boolean committed = false;
            boolean rolledBack = false;
            connection.setAutoCommit(false);
            try {
                repository.compareAndUpdateLifecycle(
                        connection, updatedTenant, expectedStatus, expectedVersion, actorUserId);
                eventPublisher.publish(
                        connection, updatedTenant, expectedStatus, actorUserId, normalizedReason, traceId);
                if (auditLogWriter != null) {
                    String action = "TENANT_" + updatedTenant.status().name();
                    String beforeJson = "{\"status\":\"" + expectedStatus.name() + "\",\"version\":" + expectedVersion + "}";
                    String afterJson = "{\"status\":\"" + updatedTenant.status().name() + "\",\"version\":" + updatedTenant.version() + "}";
                    auditLogWriter.append(connection, AuditLogEntry.simple(
                            updatedTenant.id(), actorUserId, "TENANT", updatedTenant.id(),
                            action, beforeJson, afterJson, normalizedReason, traceId, Instant.now()));
                }
                connection.commit();
                committed = true;
            } catch (SQLException | RuntimeException | Error failure) {
                rolledBack = rollbackQuietly(connection, failure);
                throw failure;
            } finally {
                if (committed || rolledBack) {
                    restoreAutoCommitQuietly(connection, previousAutoCommit);
                }
            }
        }
    }

    public static String validateReason(String reason) {
        if (reason == null || reason.length() > MAX_REASON_LENGTH) {
            throw new BusinessException(TenantCreateErrors.TENANT_INVALID_REQUEST);
        }
        for (int i = 0; i < reason.length(); i++) {
            char ch = reason.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                throw new BusinessException(TenantCreateErrors.TENANT_INVALID_REQUEST);
            }
        }
        String normalized = stripUnicodeSpaces(reason);
        if (normalized.isEmpty()) {
            throw new BusinessException(TenantCreateErrors.TENANT_INVALID_REQUEST);
        }
        return normalized;
    }

    private static String stripUnicodeSpaces(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && isUnicodeBlank(value.charAt(start))) {
            start++;
        }
        while (end > start && isUnicodeBlank(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(start, end);
    }

    private static boolean isUnicodeBlank(char ch) {
        return Character.isWhitespace(ch) || Character.isSpaceChar(ch);
    }

    private static String validateInputs(long tenantId, long actorUserId, String reason, String traceId) {
        if (tenantId <= 0 || actorUserId <= 0 || traceId == null || traceId.isBlank()) {
            throw new BusinessException(TenantCreateErrors.TENANT_INVALID_REQUEST);
        }
        return validateReason(reason);
    }

    private static boolean rollbackQuietly(Connection connection, Throwable primary) {
        try {
            connection.rollback();
            return true;
        } catch (SQLException rollbackError) {
            primary.addSuppressed(rollbackError);
            return false;
        }
    }

    private static void restoreAutoCommitQuietly(Connection connection, boolean previousAutoCommit) {
        try {
            connection.setAutoCommit(previousAutoCommit);
        } catch (SQLException ignored) {
            // Connection closing right after this block.
        }
    }

    @FunctionalInterface
    private interface DomainAction {
        void apply(Tenant tenant);
    }
}
