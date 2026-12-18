package com.company.alop.iam.api.dto;

import java.util.Objects;

/** Safe internal error body for membership verification failures; never carries tokens. */
public final class MembershipVerificationError {
    private String code;

    public MembershipVerificationError() {
    }

    public MembershipVerificationError(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Error code is required");
        }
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
        if (!(other instanceof MembershipVerificationError that)) {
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
        return "MembershipVerificationError[code=" + code + "]";
    }
}
