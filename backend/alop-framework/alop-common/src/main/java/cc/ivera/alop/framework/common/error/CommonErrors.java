package cc.ivera.alop.framework.common.error;

/** Stable error codes used by the tenant provisioning slice. */
public final class CommonErrors {
    public static final ErrorDefinition TENANT_CONTEXT_REQUIRED =
            new ErrorDefinition("TENANT_CONTEXT_REQUIRED", 401, false, "缺少有效租户上下文");
    public static final ErrorDefinition TENANT_ACCESS_DENIED =
            new ErrorDefinition("TENANT_ACCESS_DENIED", 403, false, "无权访问当前租户");
    public static final ErrorDefinition TENANT_DISABLED =
            new ErrorDefinition("TENANT_DISABLED", 403, false, "租户已暂停");
    public static final ErrorDefinition TENANT_QUOTA_EXCEEDED =
            new ErrorDefinition("TENANT_QUOTA_EXCEEDED", 409, false, "租户配额已用尽");
    public static final ErrorDefinition IDEMPOTENCY_KEY_CONFLICT =
            new ErrorDefinition("IDEMPOTENCY_KEY_CONFLICT", 409, false, "幂等键已被不同请求使用");
    public static final ErrorDefinition OPTIMISTIC_LOCK_CONFLICT =
            new ErrorDefinition("OPTIMISTIC_LOCK_CONFLICT", 409, true, "数据已被其他用户修改");
    public static final ErrorDefinition TENANT_INVALID_STATE =
            new ErrorDefinition("TENANT_INVALID_STATE", 409, false, "租户当前状态不允许该操作");
    public static final ErrorDefinition TENANT_TERMINATION_BLOCKED =
            new ErrorDefinition("TENANT_TERMINATION_BLOCKED", 409, false, "租户尚未满足注销条件");
    public static final ErrorDefinition TENANT_PACKAGE_NOT_FOUND =
            new ErrorDefinition("TENANT_PACKAGE_NOT_FOUND", 404, false, "租户套餐不存在或不可用");
    public static final ErrorDefinition TENANT_CREATE_REQUEST_CONFLICT =
            new ErrorDefinition("TENANT_CREATE_REQUEST_CONFLICT", 409, false, "租户创建请求标识已被使用");
    public static final ErrorDefinition INTERNAL_AUTH_FAILED =
            new ErrorDefinition("INTERNAL_AUTH_FAILED", 503, false, "内部服务调用鉴权失败");
    public static final ErrorDefinition DEPENDENCY_UNAVAILABLE =
            new ErrorDefinition("DEPENDENCY_UNAVAILABLE", 503, true, "下游服务不可用");
    public static final ErrorDefinition RATE_LIMITED =
            new ErrorDefinition("RATE_LIMITED", 429, true, "请求过于频繁，请稍后重试");
    public static final ErrorDefinition SERVICE_DEGRADED =
            new ErrorDefinition("SERVICE_DEGRADED", 503, true, "下游服务已触发熔断保护，请稍后重试");

    private CommonErrors() {
    }
}
