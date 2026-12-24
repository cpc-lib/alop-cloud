package com.company.alop.integration.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

/** Stable business error definitions for the platform-integration bounded context. */
public final class IntegrationErrorCodes {

    public static final ErrorDefinition INVALID_TASK_STATE =
            new ErrorDefinition("INTEGRATION_TASK_INVALID_STATE", 409, false, "集成任务当前状态不允许该操作");
    public static final ErrorDefinition INVALID_PROVIDER_STATE =
            new ErrorDefinition("INTEGRATION_PROVIDER_INVALID_STATE", 409, false, "外部服务商当前状态不允许该操作");
    public static final ErrorDefinition PROVIDER_NOT_FOUND =
            new ErrorDefinition("INTEGRATION_PROVIDER_NOT_FOUND", 404, false, "外部服务商不存在");
    public static final ErrorDefinition PROVIDER_CREDENTIAL_INVALID =
            new ErrorDefinition("INTEGRATION_PROVIDER_CREDENTIAL_INVALID", 409, false, "服务商关联凭证无效、已过期或已吊销");
    public static final ErrorDefinition INVALID_CREDENTIAL_REFERENCE =
            new ErrorDefinition("INTEGRATION_CREDENTIAL_REFERENCE_INVALID", 400, false, "仅允许存储凭证引用，禁止存储明文密钥");
    public static final ErrorDefinition CREDENTIAL_INVALID_STATE =
            new ErrorDefinition("INTEGRATION_CREDENTIAL_INVALID_STATE", 409, false, "凭证元数据当前状态不允许该操作");
    public static final ErrorDefinition CREDENTIAL_NOT_FOUND =
            new ErrorDefinition("INTEGRATION_CREDENTIAL_NOT_FOUND", 404, false, "凭证元数据不存在");
    public static final ErrorDefinition WEBHOOK_NOT_FOUND =
            new ErrorDefinition("INTEGRATION_WEBHOOK_NOT_FOUND", 404, false, "Webhook 订阅不存在");
    public static final ErrorDefinition WEBHOOK_DISABLED =
            new ErrorDefinition("INTEGRATION_WEBHOOK_DISABLED", 403, false, "Webhook 订阅已禁用");
    public static final ErrorDefinition WEBHOOK_VERIFIER_NOT_CONFIGURED =
            new ErrorDefinition("CALLBACK_VERIFIER_NOT_CONFIGURED", 503, false, "回调验签密钥未配置");
    public static final ErrorDefinition WEBHOOK_SIGNATURE_INVALID =
            new ErrorDefinition("INTEGRATION_WEBHOOK_SIGNATURE_INVALID", 403, false, "Webhook HMAC-SHA256 签名校验失败");
    public static final ErrorDefinition TENANT_SCOPE_MISMATCH =
            new ErrorDefinition("INTEGRATION_TENANT_SCOPE_MISMATCH", 403, false, "跨租户访问被拒绝");
    public static final ErrorDefinition OPTIMISTIC_VERSION_CONFLICT =
            new ErrorDefinition("INTEGRATION_VERSION_CONFLICT", 409, true, "数据版本冲突，请重试");

    private IntegrationErrorCodes() {
    }
}
