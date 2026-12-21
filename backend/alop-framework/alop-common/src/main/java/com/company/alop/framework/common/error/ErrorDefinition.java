package com.company.alop.framework.common.error;

/** Stable, externally safe error identity shared by HTTP and background processing. */
public record ErrorDefinition(String code, int httpStatus, boolean retryable, String message) {
    public ErrorDefinition {
        if (code == null || code.isBlank() || code.length() > 128) {
            throw new IllegalArgumentException("Error code is required");
        }
        if (httpStatus < 100 || httpStatus > 599) {
            throw new IllegalArgumentException("HTTP status must be a valid response code");
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Error message is required");
        }
    }
}
