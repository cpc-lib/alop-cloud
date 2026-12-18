package com.company.alop.tenant.provisioning;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.tenant.application.provisioning.TenantProvisioningPolicy;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TenantProvisioningPolicyTest {
    @Test
    void buildsRouteFromExplicitConfiguration() {
        TenantProvisioningPolicy policy = new TenantProvisioningPolicy(
                " SHARED_SCHEMA ", " ds-primary ", " cn-east-1 ", " alop ");

        assertTrue(policy.routeConfigured());
        TenantProvisioningPolicy.Route route = policy.route();
        assertEquals("SHARED_SCHEMA", route.routeType());
        assertEquals("ds-primary", route.datasourceKey());
        assertNull(route.schemaName());
        assertEquals("cn-east-1", route.region());
        assertEquals("alop-storage", route.storageNamespace());
        assertEquals("alop-search", route.searchNamespace());
        assertEquals("ACTIVE", route.status());
    }

    @Test
    void allowsOptionalRegionAndNamespacePrefixToBeBlank() {
        TenantProvisioningPolicy policy = new TenantProvisioningPolicy("SHARED_SCHEMA", "ds-primary", " ", null);

        assertTrue(policy.routeConfigured());
        TenantProvisioningPolicy.Route route = policy.route();
        assertNull(route.region());
        assertNull(route.storageNamespace());
        assertNull(route.searchNamespace());
    }

    @Test
    void rejectsMissingOrOversizedRouteProperties() {
        assertFalse(new TenantProvisioningPolicy(null, "ds-primary", "cn", "ns").routeConfigured());
        assertFalse(new TenantProvisioningPolicy(" ", "ds-primary", "cn", "ns").routeConfigured());
        assertFalse(new TenantProvisioningPolicy("SHARED_SCHEMA", null, "cn", "ns").routeConfigured());
        assertFalse(new TenantProvisioningPolicy("SHARED_SCHEMA", " ", "cn", "ns").routeConfigured());
        assertFalse(new TenantProvisioningPolicy("R".repeat(33), "ds-primary", "cn", "ns").routeConfigured());
        assertFalse(new TenantProvisioningPolicy("SHARED_SCHEMA", "D".repeat(129), "cn", "ns").routeConfigured());
        assertFalse(new TenantProvisioningPolicy("SHARED_SCHEMA", "ds-primary", "R".repeat(65), "ns").routeConfigured());
        assertFalse(new TenantProvisioningPolicy("SHARED_SCHEMA", "ds-primary", "cn", "N".repeat(101)).routeConfigured());

        TenantProvisioningPolicy missing = new TenantProvisioningPolicy(null, "ds-primary", null, null);
        assertThrows(IllegalStateException.class, missing::route);
    }

    @Test
    void extractsOnlyExplicitlyDeclaredFeaturesWithoutImplicitDefaults() {
        TenantProvisioningPolicy policy = new TenantProvisioningPolicy("SHARED_SCHEMA", "ds-primary", null, null);

        assertEquals(List.of(), policy.features(null));
        assertEquals(List.of(), policy.features(" "));
        assertEquals(List.of(), policy.features("{}"));
        assertEquals(List.of(), policy.features("{\"maxUsers\":500}"));
        assertEquals(List.of(), policy.features("{\"features\":null}"));
        assertEquals(List.of("billing", "crm"),
                policy.features("{\"features\":[\"billing\",\"crm\",\"billing\"],\"other\":true}"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not-json",
            "[]",
            "{\"features\":\"billing\"}",
            "{\"features\":[123]}",
            "{\"features\":[\"\"]}",
            "{\"features\":[\"   \"]}",
            "{\"features\":[\" billing \"]}"
    })
    void rejectsMalformedOrInvalidFeatureDeclarations(String capabilityJson) {
        TenantProvisioningPolicy policy = new TenantProvisioningPolicy("SHARED_SCHEMA", "ds-primary", null, null);

        assertThrows(IllegalArgumentException.class, () -> policy.features(capabilityJson));
    }

    @Test
    void rejectsFeatureKeysExceedingColumnLimit() {
        TenantProvisioningPolicy policy = new TenantProvisioningPolicy("SHARED_SCHEMA", "ds-primary", null, null);
        String capabilityJson = "{\"features\":[\"" + "f".repeat(129) + "\"]}";

        assertThrows(IllegalArgumentException.class, () -> policy.features(capabilityJson));
    }
}
