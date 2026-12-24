package com.company.alop.tenant.api.enums;

/** Supported tenant storage and datasource isolation strategies. */
public enum TenantRouteType {
    SHARED_SCHEMA,
    DEDICATED_SCHEMA,
    DEDICATED_DATASOURCE
}
