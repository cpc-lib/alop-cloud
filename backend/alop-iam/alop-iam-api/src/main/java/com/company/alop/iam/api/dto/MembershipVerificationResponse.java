package com.company.alop.iam.api.dto;

import java.util.Objects;

/** Minimal verified membership identity returned by POST /internal/iam/v1/membership/verify. */
public final class MembershipVerificationResponse {
    private long userId;
    private long tenantId;
    private long membershipId;

    public MembershipVerificationResponse() {
    }

    public MembershipVerificationResponse(long userId, long tenantId, long membershipId) {
        if (userId <= 0 || tenantId <= 0 || membershipId <= 0) {
            throw new IllegalArgumentException("Verified membership identities must be positive");
        }
        this.userId = userId;
        this.tenantId = tenantId;
        this.membershipId = membershipId;
    }

    public long getUserId() {
        return userId;
    }

    public void setUserId(long userId) {
        this.userId = userId;
    }

    public long getTenantId() {
        return tenantId;
    }

    public void setTenantId(long tenantId) {
        this.tenantId = tenantId;
    }

    public long getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(long membershipId) {
        this.membershipId = membershipId;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MembershipVerificationResponse that)) {
            return false;
        }
        return userId == that.userId
                && tenantId == that.tenantId
                && membershipId == that.membershipId;
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, tenantId, membershipId);
    }

    @Override
    public String toString() {
        return "MembershipVerificationResponse[userId=" + userId
                + ", tenantId=" + tenantId
                + ", membershipId=" + membershipId + "]";
    }
}
