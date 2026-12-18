package com.company.alop.tenant.application.error;

import com.company.alop.framework.common.error.ErrorDefinition;

/** Tenant-owned stable error definitions for the v2 create REST boundary. */
public final class TenantCreateErrors {
    public static final ErrorDefinition TENANT_INVALID_REQUEST =
            new ErrorDefinition("TENANT_INVALID_REQUEST", 400, false, "租户创建请求参数不合法");
    public static final ErrorDefinition TENANT_CREATE_NOT_READY =
            new ErrorDefinition("TENANT_CREATE_NOT_READY", 503, true, "租户创建前置依赖暂不可用");

    private TenantCreateErrors() {
    }
}
