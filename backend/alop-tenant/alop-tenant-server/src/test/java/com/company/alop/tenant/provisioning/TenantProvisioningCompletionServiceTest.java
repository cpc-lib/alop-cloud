package com.company.alop.tenant.provisioning;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.tenant.application.provisioning.TenantProvisioningCompletionService;
import com.company.alop.tenant.application.provisioning.TenantProvisioningPolicy;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;
import java.util.Spliterators;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TenantProvisioningCompletionServiceTest {
    private TenantProvisioningFixture f;

    @BeforeEach
    void setup() throws Exception {
        f = new TenantProvisioningFixture();
    }

    @AfterEach
    void close() throws Exception {
        f.close();
    }

    @Test
    void matchingCompletionInitializesBaselineTransitionsToActiveAndEnqueuesTenantCreated() throws Exception {
        f.process(f.completionService(f.configuredPolicy()), f.completedEvent());

        assertEquals("ACTIVE", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("1", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals("Asia/Tokyo", f.value("SELECT timezone FROM tenant WHERE id=42"));
        assertEquals("USD", f.value("SELECT currency FROM tenant WHERE id=42"));
        assertEquals(1, f.count("tenant_quota"));
        assertEquals(2, f.count("tenant_feature"));
        assertEquals(1, f.count("tenant_route"));
        assertEquals(0, f.count("tenant_config"));
        assertEquals(0, f.count("tenant_branding"));
        assertEquals(0, f.count("support_session"));
        assertEquals(0, f.count("integration_task"));
        assertEquals(1, f.count("mq_outbox"));

        ObjectNode created = f.outboxPayload();
        assertEquals("tenant.tenant.created.v1", created.path("eventType").asText());
        assertEquals("1.0", created.path("eventVersion").asText());
        assertEquals("Tenant", created.path("aggregateType").asText());
        assertEquals("42", created.path("aggregateId").asText());
        assertEquals(1L, created.path("aggregateVersion").asLong());
        assertEquals("42", created.path("tenantId").asText());
        assertEquals("trace-42", created.path("traceId").asText());
        assertEquals("create-42", created.path("correlationId").asText());

        ObjectNode data = (ObjectNode) created.path("data");
        assertEquals(Set.of("tenantId", "tenantCreateRequestId", "tenantCode", "tenantName",
                        "tenantType", "packageId", "adminUserId", "timezone", "currency"),
                new HashSet<>(StreamSupport.stream(
                        Spliterators.spliteratorUnknownSize(data.fieldNames(), 0), false).toList()));
        assertEquals("42", data.path("tenantId").asText());
        assertEquals("create-42", data.path("tenantCreateRequestId").asText());
        assertEquals("acme-42", data.path("tenantCode").asText());
        assertEquals("Acme Corp", data.path("tenantName").asText());
        assertEquals("ENTERPRISE", data.path("tenantType").asText());
        assertEquals(1L, data.path("packageId").asLong());
        assertEquals(7L, data.path("adminUserId").asLong());
        assertEquals("Asia/Tokyo", data.path("timezone").asText());
        assertEquals("USD", data.path("currency").asText());
    }

    @Test
    void rejectsMismatchedRequestIdWithoutMutatingTenantOrBaselineEvenWithoutRouteConfig() throws Exception {
        ObjectNode event = f.completedEvent();
        ((ObjectNode) event.path("data")).put("tenantCreateRequestId", "other-request-99");

        f.process(f.completionService(f.unconfiguredPolicy()), event);

        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("0", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("tenant_quota"));
        assertEquals(0, f.count("tenant_feature"));
        assertEquals(0, f.count("tenant_route"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals(1, f.count("integration_task"));
        assertEquals(TenantProvisioningCompletionService.STATE_CONFLICT,
                f.value("SELECT last_error_code FROM integration_task"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "SUSPENDED", "EXPIRED", "TERMINATING", "TERMINATED"})
    void rejectsNonCreatingTenantWithoutMutatingVersionOrPublishingCreated(String status) throws Exception {
        f.sql("UPDATE tenant SET status='" + status + "', version=3 WHERE id=42");

        f.process(f.completionService(f.configuredPolicy()), f.completedEvent());

        assertEquals(status, f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("3", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("tenant_quota"));
        assertEquals(0, f.count("tenant_route"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals(1, f.count("integration_task"));
        assertEquals(TenantProvisioningCompletionService.STATE_CONFLICT,
                f.value("SELECT last_error_code FROM integration_task"));
    }

    @Test
    void missingRouteConfigurationLeavesTenantCreatingAndCreatesManualTask() throws Exception {
        f.process(f.completionService(f.unconfiguredPolicy()), f.completedEvent());

        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("0", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("tenant_quota"));
        assertEquals(0, f.count("tenant_feature"));
        assertEquals(0, f.count("tenant_route"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals(1, f.count("integration_task"));
        assertEquals(TenantProvisioningPolicy.ROUTE_UNAVAILABLE,
                f.value("SELECT last_error_code FROM integration_task"));
    }

    @Test
    void malformedCapabilityJsonLeavesTenantCreatingAndCreatesManualTask() throws Exception {
        f.updatePackageCapability(1L, "{\"features\":\"invalid\"}");

        f.process(f.completionService(f.configuredPolicy()), f.completedEvent());

        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("0", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("tenant_quota"));
        assertEquals(0, f.count("tenant_route"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals(1, f.count("integration_task"));
        assertEquals(TenantProvisioningPolicy.CAPABILITY_INVALID,
                f.value("SELECT last_error_code FROM integration_task"));
    }

    @Test
    void missingPackageRowLeavesTenantCreatingAndCreatesManualTask() throws Exception {
        f.sql("DELETE FROM tenant_package WHERE id=1");

        f.process(f.completionService(f.configuredPolicy()), f.completedEvent());

        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("0", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("tenant_quota"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals(1, f.count("integration_task"));
        assertEquals(TenantProvisioningPolicy.CAPABILITY_INVALID,
                f.value("SELECT last_error_code FROM integration_task"));
    }

    @Test
    void missingTenantRecordsManualTaskWithoutOutbox() throws Exception {
        f.sql("DELETE FROM tenant WHERE id=42");

        f.process(f.completionService(f.configuredPolicy()), f.completedEvent());

        assertEquals(0, f.count("mq_outbox"));
        assertEquals(1, f.count("integration_task"));
        assertEquals(TenantProvisioningCompletionService.TENANT_NOT_FOUND,
                f.value("SELECT last_error_code FROM integration_task"));
    }

    @Test
    void iamFailedEventKeepsTenantCreatingAndRecordsStableManualTask() throws Exception {
        f.process(f.completionService(f.configuredPolicy()),
                f.failedEvent("TENANT_ADMIN_USER_UNAVAILABLE"));

        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("0", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("tenant_quota"));
        assertEquals(0, f.count("tenant_route"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals(1, f.count("integration_task"));
        assertEquals("TENANT_ADMIN_USER_UNAVAILABLE",
                f.value("SELECT last_error_code FROM integration_task"));
        assertEquals("1", f.value("SELECT manual_required FROM integration_task"));
    }

    @Test
    void iamFailedEventWithMismatchedRequestOrActiveTenantRecordsStateConflictWithoutMutation() throws Exception {
        f.sql("UPDATE tenant SET status='ACTIVE', version=1 WHERE id=42");

        f.process(f.completionService(f.configuredPolicy()),
                f.failedEvent("TENANT_ADMIN_USER_UNAVAILABLE"));

        assertEquals("ACTIVE", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("1", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(1, f.count("integration_task"));
        assertEquals(TenantProvisioningCompletionService.STATE_CONFLICT,
                f.value("SELECT last_error_code FROM integration_task"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"extraEnvelope", "extraData", "badCorrelation", "wrongVersion", "wrongAggregate", "badOccurredAt", "tenantMismatch", "zeroAdmin"})
    void malformedAddressableCompletionEventRecordsInvalidEventTaskWithoutMutation(String defect) throws Exception {
        ObjectNode event = f.completedEvent();
        ObjectNode data = (ObjectNode) event.path("data");
        switch (defect) {
            case "extraEnvelope" -> event.put("Authorization", "Bearer leak");
            case "extraData" -> data.put("extra", "forbidden");
            case "badCorrelation" -> event.put("correlationId", 12345);
            case "wrongVersion" -> event.put("eventVersion", "2.0");
            case "wrongAggregate" -> event.put("aggregateId", "99");
            case "badOccurredAt" -> event.put("occurredAt", "not-a-timestamp");
            case "tenantMismatch" -> data.put("tenantId", "99");
            case "zeroAdmin" -> data.put("adminUserId", 0);
        }

        f.process(f.completionService(f.configuredPolicy()), event);

        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals(0, f.count("tenant_quota"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals(1, f.count("integration_task"));
        assertEquals(TenantProvisioningCompletionService.INVALID_EVENT,
                f.value("SELECT last_error_code FROM integration_task"));
    }

    @Test
    void reusesMatchingPreExistingBaselineRowsIdempotentlyAndActivatesTenant() throws Exception {
        f.sql("INSERT INTO tenant_quota (id, tenant_id) VALUES (9001, 42)");
        f.sql("INSERT INTO tenant_feature (id, tenant_id, feature_key, enabled) VALUES (9002, 42, 'asset_ledger', 1)");
        f.sql("INSERT INTO tenant_route (tenant_id, route_type, datasource_key, schema_name, region, "
                + "storage_namespace, search_namespace, status, route_version) "
                + "VALUES (42, 'SHARED_SCHEMA', 'ds-primary', NULL, 'cn-east-1', 't-shared-storage', "
                + "'t-shared-search', 'ACTIVE', 0)");

        f.process(f.completionService(f.configuredPolicy()), f.completedEvent());

        assertEquals("ACTIVE", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("1", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(1, f.count("tenant_quota"));
        assertEquals(2, f.count("tenant_feature"));
        assertEquals(1, f.count("tenant_route"));
        assertEquals(1, f.count("mq_outbox"));
        assertEquals(0, f.count("integration_task"));
    }

    @Test
    void conflictingPreExistingRouteRecordsStateConflictAndRollsBackNewBaselineRows() throws Exception {
        f.sql("INSERT INTO tenant_route (tenant_id, route_type, datasource_key, schema_name, region, "
                + "storage_namespace, search_namespace, status, route_version) "
                + "VALUES (42, 'SHARED_SCHEMA', 'ds-other', NULL, 'cn-east-1', 't-shared-storage', "
                + "'t-shared-search', 'ACTIVE', 0)");

        f.process(f.completionService(f.configuredPolicy()), f.completedEvent());

        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("0", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("tenant_quota"));
        assertEquals(0, f.count("tenant_feature"));
        assertEquals("ds-other", f.value("SELECT datasource_key FROM tenant_route WHERE tenant_id=42"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals(1, f.count("integration_task"));
        assertEquals(TenantProvisioningCompletionService.STATE_CONFLICT,
                f.value("SELECT last_error_code FROM integration_task"));
    }

    @Test
    void outboxSqlFailureRollsBackBaselineAndTenantActivationAtomically() throws Exception {
        f.sql("ALTER TABLE mq_outbox ADD CONSTRAINT reject_outbox CHECK (id < 0)");

        assertThrows(SQLException.class,
                () -> f.process(f.completionService(f.configuredPolicy()), f.completedEvent()));

        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("0", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("tenant_quota"));
        assertEquals(0, f.count("tenant_feature"));
        assertEquals(0, f.count("tenant_route"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals(0, f.count("integration_task"));
    }
}
