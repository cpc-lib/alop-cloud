package com.company.alop.invoice.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

/** Stable domain errors for invoice aggregate transitions. */
public final class InvoiceErrors {
    public static final ErrorDefinition INVALID_STATE =
            new ErrorDefinition("INVOICE_INVALID_STATE", 409, false,
                    "发票当前状态不允许该操作");
    public static final ErrorDefinition PROVIDER_RESULT_REQUIRED =
            new ErrorDefinition("INVOICE_PROVIDER_RESULT_REQUIRED", 422, false,
                    "开票结果缺少服务商凭据");

    private InvoiceErrors() {
    }
}
