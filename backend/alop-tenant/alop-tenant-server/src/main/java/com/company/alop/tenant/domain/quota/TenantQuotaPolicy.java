package com.company.alop.tenant.domain.quota;

/** Stateless quota capacity checks supporting unlimited (-1) limits. */
public final class TenantQuotaPolicy {
    private TenantQuotaPolicy() {
    }

    public static boolean canConsume(long limitValue, long usedValue, long delta) {
        if (delta < 0 || usedValue < 0 || limitValue < TenantQuota.UNLIMITED) {
            return false;
        }
        if (limitValue == TenantQuota.UNLIMITED) {
            return true;
        }
        if (usedValue > limitValue) {
            return false;
        }
        return delta <= (limitValue - usedValue);
    }

    public static boolean withinPackageLimit(long packageLimit, long currentUsed) {
        return canConsume(packageLimit, currentUsed, 0L);
    }
}
