package com.company.alop.workflow.api.enums;

import java.util.Locale;
import java.util.Optional;

/** Supported approval decisions for completing a human review task. */
public enum ApprovalDecision {
    APPROVED,
    REJECTED;

    public static Optional<ApprovalDecision> fromRaw(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (ApprovalDecision value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
