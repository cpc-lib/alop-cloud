package com.company.alop.tenant.application.provisioning;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.mq.RabbitEventEnvelope;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import com.company.alop.tenant.domain.repository.TenantRepository;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantProvisioningRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Consumes IAM provisioning outcomes inside the Tenant Inbox transaction.
 * Only a matching {@code tenantCreateRequestId} on a CREATING Tenant initializes
 * the baseline, transitions to ACTIVE, and enqueues {@code tenant.tenant.created.v1}.
 */
public final class TenantProvisioningCompletionService {
    public static final String SERVICE = "alop-tenant";
    public static final String CREATED_EVENT = "tenant.tenant.created.v1";
    public static final String INVALID_EVENT = "TENANT_PROVISIONING_INVALID_EVENT";
    public static final String TENANT_NOT_FOUND = "TENANT_PROVISIONING_TENANT_NOT_FOUND";
    public static final String STATE_CONFLICT = "TENANT_PROVISIONING_STATE_CONFLICT";
    private static final ObjectMapper JSON = new ObjectMapper();
    private final TenantProvisioningEventParser parser = new TenantProvisioningEventParser();
    private final TenantRepository tenantRepository;
    private final JdbcTenantProvisioningRepository provisioningRepository;
    private final TenantProvisioningPolicy policy;
    private final JdbcOutboxStore outbox;
    private final LongSupplier ids;
    private final InternalEventContext.Provider provider;

    public TenantProvisioningCompletionService(TenantRepository tenantRepository,
            JdbcTenantProvisioningRepository provisioningRepository, TenantProvisioningPolicy policy,
            JdbcOutboxStore outbox, LongSupplier ids, InternalEventContext.Provider provider) {
        this.tenantRepository = tenantRepository;
        this.provisioningRepository = provisioningRepository;
        this.policy = policy;
        this.outbox = outbox;
        this.ids = ids;
        this.provider = provider;
    }

    /** Called inside the internal Inbox transaction. Deterministic failures become tasks. */
    public void handle(Connection db, RabbitEventEnvelope envelope) throws SQLException {
        if (db.getAutoCommit()) {
            throw new IllegalStateException("Provisioning completion requires an explicit transaction");
        }
        provider.context().requireService(SERVICE);
        if (TenantProvisioningEventParser.COMPLETED.equals(envelope.eventType())) {
            complete(db, envelope);
        } else if (TenantProvisioningEventParser.FAILED.equals(envelope.eventType())) {
            recordIamFailure(db, envelope);
        } else {
            throw new IllegalArgumentException("Unsupported Tenant provisioning event");
        }
    }

    private void complete(Connection db, RabbitEventEnvelope envelope) throws SQLException {
        TenantProvisioningEventParser.Completed event = parser.parseCompleted(envelope);
        if (!event.valid()) {
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), INVALID_EVENT);
            return;
        }
        Optional<Tenant> found = tenantRepository.findByIdForUpdate(db, event.tenantId());
        if (found.isEmpty()) {
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), TENANT_NOT_FOUND);
            return;
        }
        Tenant tenant = found.get();
        if (tenant.status() != TenantStatus.CREATING
                || !event.requestId().equals(tenant.tenantCreateRequestId())) {
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), STATE_CONFLICT);
            return;
        }
        if (!policy.routeConfigured()) {
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), TenantProvisioningPolicy.ROUTE_UNAVAILABLE);
            return;
        }
        if (tenant.packageId() == null || tenant.packageId() <= 0) {
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), STATE_CONFLICT);
            return;
        }
        Optional<String> capability = provisioningRepository.packageCapability(db,
                tenant.packageId());
        if (capability.isEmpty()) {
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), TenantProvisioningPolicy.CAPABILITY_INVALID);
            return;
        }
        List<String> features;
        try {
            features = policy.features(capability.get());
        } catch (IllegalArgumentException invalidCapability) {
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), TenantProvisioningPolicy.CAPABILITY_INVALID);
            return;
        }

        long expectedVersion = tenant.version();
        Savepoint baselineSavepoint = db.setSavepoint();
        try {
            provisioningRepository.initializeBaseline(db, tenant, policy.route(), features);
        } catch (TenantBaselineConflictException conflict) {
            if (conflict.getSuppressed().length > 0) {
                throw new SQLException("Baseline cleanup failed after conflict", conflict);
            }
            db.rollback(baselineSavepoint);
            db.releaseSavepoint(baselineSavepoint);
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), STATE_CONFLICT);
            return;
        }
        db.releaseSavepoint(baselineSavepoint);
        tenant.provisionSucceeded();
        tenantRepository.updateLifecycle(db, tenant, expectedVersion);
        publishCreated(db, envelope, event, tenant);
    }

    private void recordIamFailure(Connection db, RabbitEventEnvelope envelope) throws SQLException {
        TenantProvisioningEventParser.Failed event = parser.parseFailed(envelope);
        if (!event.valid() || event.errorCode() == null) {
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), INVALID_EVENT);
            return;
        }
        Optional<Tenant> found = tenantRepository.findByIdForUpdate(db, event.tenantId());
        if (found.isEmpty()) {
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), TENANT_NOT_FOUND);
            return;
        }
        Tenant tenant = found.get();
        if (tenant.status() != TenantStatus.CREATING
                || !event.requestId().equals(tenant.tenantCreateRequestId())) {
            provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                    event.traceId(), STATE_CONFLICT);
            return;
        }
        provisioningRepository.recordFailure(db, event.tenantId(), envelope.eventId(),
                event.traceId(), event.errorCode());
    }

    private void publishCreated(Connection db, RabbitEventEnvelope original,
            TenantProvisioningEventParser.Completed request, Tenant tenant) throws SQLException {
        String eventId = UUID.nameUUIDFromBytes((SERVICE + ":" + original.eventId() + ":"
                + CREATED_EVENT).getBytes(StandardCharsets.UTF_8)).toString();
        String tenantId = Long.toString(tenant.id());
        ObjectNode data = JSON.createObjectNode()
                .put("tenantId", tenantId)
                .put("tenantCreateRequestId", tenant.tenantCreateRequestId())
                .put("tenantCode", tenant.tenantCode())
                .put("tenantName", tenant.tenantName())
                .put("tenantType", tenant.tenantType())
                .put("packageId", tenant.packageId())
                .put("adminUserId", request.adminUserId())
                .put("timezone", tenant.timezone())
                .put("currency", tenant.currency());
        ObjectNode event = JSON.createObjectNode()
                .put("eventId", eventId)
                .put("eventType", CREATED_EVENT)
                .put("eventVersion", "1.0")
                .put("tenantId", tenantId)
                .put("aggregateType", "Tenant")
                .put("aggregateId", tenantId)
                .put("aggregateVersion", tenant.version())
                .put("traceId", request.traceId())
                .put("occurredAt", Instant.now().toString());
        if (request.correlationId() != null) {
            event.put("correlationId", request.correlationId());
        }
        event.set("data", data);
        outbox.enqueue(db, provider.context(), SERVICE, new OutboxEvent(ids.getAsLong(),
                tenant.id(), eventId, "Tenant", tenantId, tenant.version(), CREATED_EVENT,
                "1.0", event.toString()));
    }
}
