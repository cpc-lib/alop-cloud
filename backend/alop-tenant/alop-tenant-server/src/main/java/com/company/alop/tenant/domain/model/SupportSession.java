package com.company.alop.tenant.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/** Domain model representing an audited platform {@code support_session}. */
public final class SupportSession {
    public enum Status {
        ACTIVE,
        REVOKED,
        EXPIRED
    }

    private final long id;
    private final long platformUserId;
    private final TenantId tenantId;
    private final String reason;
    private final Set<String> permissions;
    private final Instant startTime;
    private final Instant expireTime;
    private Status status;
    private final Instant createdAt;

    public SupportSession(long id, long platformUserId, TenantId tenantId, String reason,
            Set<String> permissions, Instant startTime, Instant expireTime, Status status,
            Instant createdAt) {
        if (id <= 0 || platformUserId <= 0) {
            throw new IllegalArgumentException("SupportSession id and platformUserId must be positive");
        }
        this.id = id;
        this.platformUserId = platformUserId;
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
        if (reason == null || reason.isBlank() || reason.trim().length() > 512) {
            throw new IllegalArgumentException("reason must be 1-512 characters");
        }
        this.reason = reason.trim();
        this.permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
        this.startTime = Objects.requireNonNull(startTime, "startTime");
        this.expireTime = Objects.requireNonNull(expireTime, "expireTime");
        if (!expireTime.isAfter(startTime)) {
            throw new IllegalArgumentException("expireTime must be after startTime");
        }
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public boolean isActiveAt(Instant now) {
        Objects.requireNonNull(now, "now");
        return status == Status.ACTIVE && !now.isBefore(startTime) && now.isBefore(expireTime);
    }

    public boolean grants(String permissionCode, Instant now) {
        return permissionCode != null && isActiveAt(now) && permissions.contains(permissionCode);
    }

    public void revoke() {
        if (status != Status.ACTIVE) {
            throw new IllegalStateException("Only ACTIVE support session can be revoked");
        }
        this.status = Status.REVOKED;
    }

    public long id() { return id; }
    public long platformUserId() { return platformUserId; }
    public TenantId tenantId() { return tenantId; }
    public String reason() { return reason; }
    public Set<String> permissions() { return permissions; }
    public Instant startTime() { return startTime; }
    public Instant expireTime() { return expireTime; }
    public Status status() { return status; }
    public Instant createdAt() { return createdAt; }
}
