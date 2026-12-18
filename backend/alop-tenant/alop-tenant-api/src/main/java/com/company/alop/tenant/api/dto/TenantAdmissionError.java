package com.company.alop.tenant.api.dto;

import java.util.Objects;

/** Stable error payload for internal Tenant admission endpoint. */
public final class TenantAdmissionError {
    private String code;

    public TenantAdmissionError() {
    }

    public TenantAdmissionError(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TenantAdmissionError that)) {
            return false;
        }
        return Objects.equals(code, that.code);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code);
    }

    @Override
    public String toString() {
        return "TenantAdmissionError{code='" + code + "'}";
    }
}
