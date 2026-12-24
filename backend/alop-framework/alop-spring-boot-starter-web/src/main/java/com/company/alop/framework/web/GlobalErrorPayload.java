package com.company.alop.framework.web;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Structured error payload returned by global exception handlers.
 */
public record GlobalErrorPayload(
        String code,
        String message,
        String traceId,
        String path,
        Instant timestamp,
        Map<String, Object> details
) {

    public GlobalErrorPayload {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        code = code.trim();
        message = message == null ? "" : message.trim();
        traceId = traceId == null ? "" : traceId.trim();
        path = path == null ? "" : path.trim();
        Objects.requireNonNull(timestamp, "timestamp must not be null");
        details = details == null ? Map.of() : Map.copyOf(details);
    }

    public static GlobalErrorPayload of(String code, String message, String traceId, String path, Instant timestamp) {
        return new GlobalErrorPayload(code, message, traceId, path, timestamp, Map.of());
    }
}
