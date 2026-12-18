package com.company.alop.tenant.provisioning;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.tenant.domain.tenant.Tenant;
import java.sql.Connection;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JdbcTenantProvisioningRepositoryTest {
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
    void initializesQuotaDefaultsDeclaredFeaturesAndConfiguredRouteWithoutUntargetedTables() throws Exception {
        try (Connection db = f.dataSource.getConnection()) {
            db.setAutoCommit(false);
            Tenant tenant = f.tenantRepository.findByIdForUpdate(db, 42L).orElseThrow();
            assertEquals("Asia/Tokyo", tenant.timezone());
            assertEquals("USD", tenant.currency());

            String capability = f.provisioningRepository.packageCapability(db, tenant.packageId()).orElseThrow();
            List<String> features = f.configuredPolicy().features(capability);
            f.provisioningRepository.initializeBaseline(db, tenant, f.configuredPolicy().route(), features);
            db.commit();
        }

        assertEquals(1, f.count("tenant_quota"));
        assertEquals("100", f.value("SELECT max_users FROM tenant_quota WHERE tenant_id=42"));
        assertEquals("1000", f.value("SELECT max_assets FROM tenant_quota WHERE tenant_id=42"));
        assertEquals("10000", f.value("SELECT max_resources FROM tenant_quota WHERE tenant_id=42"));
        assertEquals("10737418240", f.value("SELECT max_storage_bytes FROM tenant_quota WHERE tenant_id=42"));
        assertEquals("1000000", f.value("SELECT max_monthly_api_calls FROM tenant_quota WHERE tenant_id=42"));
        assertEquals("0", f.value("SELECT version FROM tenant_quota WHERE tenant_id=42"));

        assertEquals(2, f.count("tenant_feature"));
        assertEquals("1", f.value("SELECT enabled FROM tenant_feature WHERE tenant_id=42 AND feature_key='asset_ledger'"));
        assertEquals("1", f.value("SELECT enabled FROM tenant_feature WHERE tenant_id=42 AND feature_key='billing_core'"));

        assertEquals(1, f.count("tenant_route"));
        assertEquals("SHARED_SCHEMA", f.value("SELECT route_type FROM tenant_route WHERE tenant_id=42"));
        assertEquals("ds-primary", f.value("SELECT datasource_key FROM tenant_route WHERE tenant_id=42"));
        assertEquals("cn-east-1", f.value("SELECT region FROM tenant_route WHERE tenant_id=42"));
        assertEquals("t-shared-storage", f.value("SELECT storage_namespace FROM tenant_route WHERE tenant_id=42"));
        assertEquals("t-shared-search", f.value("SELECT search_namespace FROM tenant_route WHERE tenant_id=42"));
        assertEquals("ACTIVE", f.value("SELECT status FROM tenant_route WHERE tenant_id=42"));
        assertEquals("0", f.value("SELECT route_version FROM tenant_route WHERE tenant_id=42"));

        assertEquals("Asia/Tokyo", f.value("SELECT timezone FROM tenant WHERE id=42"));
        assertEquals("USD", f.value("SELECT currency FROM tenant WHERE id=42"));
        assertEquals(0, f.count("tenant_config"));
        assertEquals(0, f.count("tenant_branding"));
        assertEquals(0, f.count("support_session"));
    }

    @Test
    void omitsFeatureRowsWhenPackageCapabilityDeclaresNone() throws Exception {
        f.seedPackage(2L, "minimal", "{}");
        f.seedCreatingTenant(43L, "create-43", "mini-43", "Minimal", "SMB", 2L, null, null);

        try (Connection db = f.dataSource.getConnection()) {
            db.setAutoCommit(false);
            Tenant tenant = f.tenantRepository.findByIdForUpdate(db, 43L).orElseThrow();
            String capability = f.provisioningRepository.packageCapability(db, tenant.packageId()).orElseThrow();
            f.provisioningRepository.initializeBaseline(db, tenant, f.configuredPolicy().route(),
                    f.configuredPolicy().features(capability));
            db.commit();
        }

        assertEquals("Asia/Shanghai", f.value("SELECT timezone FROM tenant WHERE id=43"));
        assertEquals("CNY", f.value("SELECT currency FROM tenant WHERE id=43"));
        assertEquals(1, f.count("tenant_quota"));
        assertEquals(0, f.count("tenant_feature"));
        assertEquals(1, f.count("tenant_route"));
    }

    @Test
    void requiresExplicitTransactionForRepositoryOperations() throws Exception {
        try (Connection db = f.dataSource.getConnection()) {
            assertTrue(db.getAutoCommit());
            Tenant tenant = f.tenantRepository.findById(db, 42L).orElseThrow();
            assertThrows(IllegalStateException.class, () -> f.provisioningRepository.initializeBaseline(
                    db, tenant, f.configuredPolicy().route(), List.of()));
            assertThrows(IllegalStateException.class, () -> f.provisioningRepository.packageCapability(db, 1L));
            assertThrows(IllegalStateException.class, () -> f.provisioningRepository.recordFailure(
                    db, 42L, "event-1", "trace-1", "ERR_CODE"));
        }
    }

    @Test
    void recordsManualIntegrationTaskWithExpectedColumns() throws Exception {
        try (Connection db = f.dataSource.getConnection()) {
            db.setAutoCommit(false);
            f.provisioningRepository.recordFailure(db, 42L, "event-42", "trace-42",
                    "TENANT_PROVISIONING_ROUTE_UNAVAILABLE");
            db.commit();
        }

        assertEquals(1, f.count("integration_task"));
        assertEquals("42", f.value("SELECT tenant_id FROM integration_task"));
        assertEquals("TENANT_PROVISIONING", f.value("SELECT task_type FROM integration_task"));
        assertEquals("TENANT", f.value("SELECT business_type FROM integration_task"));
        assertEquals("42", f.value("SELECT business_id FROM integration_task"));
        assertEquals("event-42", f.value("SELECT event_id FROM integration_task"));
        assertEquals("trace-42", f.value("SELECT trace_id FROM integration_task"));
        assertEquals("OPEN", f.value("SELECT status FROM integration_task"));
        assertEquals("TENANT_PROVISIONING_ROUTE_UNAVAILABLE",
                f.value("SELECT last_error_code FROM integration_task"));
        assertEquals("1", f.value("SELECT manual_required FROM integration_task"));
    }
}
