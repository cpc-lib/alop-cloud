package com.company.alop.framework.common.error;

import java.util.Objects;

/** Carries a stable business error identity to HTTP and MQ retry classification. */
public final class BusinessException extends RuntimeException {
    private final ErrorDefinition error;

    public BusinessException(ErrorDefinition error) {
        super(Objects.requireNonNull(error, "error").message());
        this.error = error;
    }

    public BusinessException(ErrorDefinition error, Throwable cause) {
        super(Objects.requireNonNull(error, "error").message(), cause);
        this.error = error;
    }

    public ErrorDefinition error() {
        return error;
    }
}
