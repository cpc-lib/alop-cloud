package com.company.alop.tenant.application.provisioning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Explicit Tenant baseline policy. Route values come only from provisioning
 * configuration; missing values fail provisioning instead of guessing defaults.
 * Features come only from an explicit {@code features} array in the package capability.
 */
public final class TenantProvisioningPolicy {
    public static final String ROUTE_UNAVAILABLE = "TENANT_PROVISIONING_ROUTE_UNAVAILABLE";
    public static final String CAPABILITY_INVALID = "TENANT_PACKAGE_CAPABILITY_INVALID";
    private static final ObjectMapper JSON = new ObjectMapper();

    public record Route(String routeType, String datasourceKey, String schemaName, String region,
            String storageNamespace, String searchNamespace, String status) {
    }

    private final String routeType;
    private final String datasourceKey;
    private final String region;
    private final String namespacePrefix;

    public TenantProvisioningPolicy(String routeType, String datasourceKey, String region,
            String namespacePrefix) {
        this.routeType = routeType;
        this.datasourceKey = datasourceKey;
        this.region = region;
        this.namespacePrefix = namespacePrefix;
    }

    public boolean routeConfigured() {
        return nonBlank(routeType, 32)
                && nonBlank(datasourceKey, 128)
                && optionalBounded(region, 64)
                && optionalBounded(namespacePrefix, 100);
    }

    public Route route() {
        if (!routeConfigured()) {
            throw new IllegalStateException("Tenant provisioning route is not configured");
        }
        String prefix = nonBlank(namespacePrefix, 100) ? namespacePrefix.trim() : null;
        return new Route(routeType.trim(), datasourceKey.trim(), null,
                nonBlank(region, 64) ? region.trim() : null,
                prefix == null ? null : prefix + "-storage",
                prefix == null ? null : prefix + "-search", "ACTIVE");
    }

    /** Returns only explicitly declared features; unknown or malformed declarations fail closed. */
    public List<String> features(String capabilityJson) {
        if (capabilityJson == null || capabilityJson.isBlank()) {
            return List.of();
        }
        JsonNode root;
        try {
            root = JSON.readTree(capabilityJson);
        } catch (IOException invalid) {
            throw new IllegalArgumentException(CAPABILITY_INVALID, invalid);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException(CAPABILITY_INVALID);
        }
        JsonNode declared = root.get("features");
        if (declared == null || declared.isNull()) {
            return List.of();
        }
        if (!declared.isArray()) {
            throw new IllegalArgumentException(CAPABILITY_INVALID);
        }
        Set<String> features = new LinkedHashSet<>();
        for (JsonNode feature : declared) {
            if (!feature.isTextual()) {
                throw new IllegalArgumentException(CAPABILITY_INVALID);
            }
            String value = feature.textValue();
            if (value.isBlank() || value.length() > 128 || !value.equals(value.trim())) {
                throw new IllegalArgumentException(CAPABILITY_INVALID);
            }
            features.add(value);
        }
        return List.copyOf(features);
    }

    private static boolean nonBlank(String value, int maximum) {
        return value != null && !value.isBlank() && value.trim().length() <= maximum;
    }

    private static boolean optionalBounded(String value, int maximum) {
        return value == null || value.isBlank() || value.trim().length() <= maximum;
    }
}
