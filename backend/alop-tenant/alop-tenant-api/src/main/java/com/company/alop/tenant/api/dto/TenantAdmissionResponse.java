package com.company.alop.tenant.api.dto;

import java.util.Objects;

/** Internal response payload for live Tenant ACTIVE admission verification. */
public final class TenantAdmissionResponse {
    private long tenantId;
    private String status;
    private boolean acceptsBusinessTraffic;

    public TenantAdmissionResponse() {
    }

    public TenantAdmissionResponse(long tenantId, String status, boolean acceptsBusinessTraffic) {
        this.tenantId = tenantId;
        this.status = status;
        this.acceptsBusinessTraffic = acceptsBusinessTraffic;
    }

    public long getTenantId() {
        return tenantId;
    }

    public void setTenantId(long tenantId) {
        this.tenantId = tenantId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public boolean isAcceptsBusinessTraffic() {
        return acceptsBusinessTraffic;
    }

    public void setAcceptsBusinessTraffic(boolean acceptsBusinessTraffic) {
        this.acceptsBusinessTraffic = acceptsBusinessTraffic;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TenantAdmissionResponse that)) {
            return false;
        }
        return tenantId == that.tenantId
                && acceptsBusinessTraffic == that.acceptsBusinessTraffic
                && Objects.equals(status, that.status);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tenantId, status, acceptsBusinessTraffic);
    }

    @Override
    public String toString() {
        return "TenantAdmissionResponse{tenantId=" + tenantId
                + ", status='" + status + '\''
                + ", acceptsBusinessTraffic=" + acceptsBusinessTraffic + '}';
    }
}
