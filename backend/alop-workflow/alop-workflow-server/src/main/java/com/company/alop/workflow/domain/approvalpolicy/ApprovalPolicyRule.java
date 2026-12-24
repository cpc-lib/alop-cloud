package com.company.alop.workflow.domain.approvalpolicy;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Rule matching compact workflow risk levels to an ordered chain of approver roles. */
public record ApprovalPolicyRule(
        ApprovalLevel minAmountLevel,
        ApprovalLevel minDiscountLevel,
        String creditLevel,
        List<String> approverRoles,
        boolean multiLevelRequired) {

    public ApprovalPolicyRule {
        Objects.requireNonNull(approverRoles, "approverRoles must not be null");
        if (approverRoles.isEmpty()) {
            throw new IllegalArgumentException("approverRoles must not be empty");
        }
        approverRoles = List.copyOf(approverRoles.stream()
                .map(r -> {
                    if (r == null || r.isBlank()) {
                        throw new IllegalArgumentException("approver role must not be blank");
                    }
                    return r.trim().toUpperCase(Locale.ROOT);
                })
                .toList());
        creditLevel = (creditLevel == null || creditLevel.isBlank()) ? null : creditLevel.trim().toUpperCase(Locale.ROOT);
    }

    public boolean matches(String amountLevelRaw, String discountLevelRaw, String creditLevelRaw) {
        if (minAmountLevel != null) {
            ApprovalLevel actual = ApprovalLevel.fromRaw(amountLevelRaw).orElse(ApprovalLevel.LOW);
            if (!actual.isAtLeast(minAmountLevel)) {
                return false;
            }
        }
        if (minDiscountLevel != null) {
            ApprovalLevel actual = ApprovalLevel.fromRaw(discountLevelRaw).orElse(ApprovalLevel.LOW);
            if (!actual.isAtLeast(minDiscountLevel)) {
                return false;
            }
        }
        if (creditLevel != null) {
            if (creditLevelRaw == null || !creditLevel.equalsIgnoreCase(creditLevelRaw.trim())) {
                return false;
            }
        }
        return true;
    }
}
