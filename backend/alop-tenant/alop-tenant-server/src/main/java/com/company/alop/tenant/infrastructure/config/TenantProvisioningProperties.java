package com.company.alop.tenant.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Explicit route/namespace configuration required before a Tenant can become ACTIVE. */
@ConfigurationProperties(prefix = "alop.tenant.provisioning")
public final class TenantProvisioningProperties {
    private String routeType;
    private String datasourceKey;
    private String region;
    private String namespacePrefix;

    public String getRouteType() {
        return routeType;
    }

    public void setRouteType(String routeType) {
        this.routeType = routeType;
    }

    public String getDatasourceKey() {
        return datasourceKey;
    }

    public void setDatasourceKey(String datasourceKey) {
        this.datasourceKey = datasourceKey;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getNamespacePrefix() {
        return namespacePrefix;
    }

    public void setNamespacePrefix(String namespacePrefix) {
        this.namespacePrefix = namespacePrefix;
    }
}
