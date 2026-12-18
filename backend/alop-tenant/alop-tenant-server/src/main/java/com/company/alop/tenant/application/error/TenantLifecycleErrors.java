package com.company.alop.tenant.application.error;

import com.company.alop.framework.common.error.ErrorDefinition;

/** Stable Tenant-owned error definitions for lifecycle operations and internal admission. */
public final class TenantLifecycleErrors {
    public static final ErrorDefinition TENANT_NOT_FOUND =
            new ErrorDefinition("TENANT_NOT_FOUND", 404, false, "租户不存在");
    public static final ErrorDefinition TENANT_UNAVAILABLE =
            new ErrorDefinition("TENANT_UNAVAILABLE", 503, true, "租户服务或其依赖暂不可用");

    private TenantLifecycleErrors() {
    }
}
