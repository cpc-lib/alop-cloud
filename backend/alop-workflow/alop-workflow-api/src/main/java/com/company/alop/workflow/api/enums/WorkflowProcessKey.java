package com.company.alop.workflow.api.enums;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Canonical approval process keys defined by {@code spec/alop-v7.0/06-workflow/workflow-spec.md}.
 */
public enum WorkflowProcessKey {
    ASSET_ENTRY_APPROVAL("asset-entry-approval"),
    VALUATION_APPROVAL("valuation-approval"),
    SPECIAL_PRICE_APPROVAL("special-price-approval"),
    AGREEMENT_APPROVAL("agreement-approval"),
    AGREEMENT_CHANGE_APPROVAL("agreement-change-approval"),
    REFUND_APPROVAL("refund-approval"),
    MANUAL_COLLECTION_APPROVAL("manual-collection-approval"),
    INVOICE_RED_FLUSH_APPROVAL("invoice-red-flush-approval"),
    FINANCE_ADJUSTMENT_APPROVAL("finance-adjustment-approval"),
    RECONCILIATION_EXCEPTION_APPROVAL("reconciliation-exception-approval");

    private static final Set<String> ALL_CODES = Arrays.stream(values())
            .map(WorkflowProcessKey::code)
            .collect(Collectors.toUnmodifiableSet());

    private final String code;

    WorkflowProcessKey(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static Optional<WorkflowProcessKey> fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim();
        for (WorkflowProcessKey key : values()) {
            if (key.code.equals(normalized)) {
                return Optional.of(key);
            }
        }
        return Optional.empty();
    }

    public static Set<String> allCodes() {
        return ALL_CODES;
    }
}
