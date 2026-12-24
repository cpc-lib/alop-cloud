package com.company.alop.workflow.domain.approvalpolicy;

import java.util.Locale;
import java.util.Optional;

/** Ordered severity level used by approval policies for amount and discount tiers. */
public enum ApprovalLevel {
    LOW(1),
    MEDIUM(2),
    HIGH(3),
    CRITICAL(4);

    private final int rank;

    ApprovalLevel(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }

    public boolean isAtLeast(ApprovalLevel threshold) {
        return threshold == null || this.rank >= threshold.rank;
    }

    public static Optional<ApprovalLevel> fromRaw(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (ApprovalLevel level : values()) {
            if (level.name().equals(normalized)) {
                return Optional.of(level);
            }
        }
        return Optional.empty();
    }
}
