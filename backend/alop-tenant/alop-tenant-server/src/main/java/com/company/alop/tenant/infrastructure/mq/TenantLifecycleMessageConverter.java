package com.company.alop.tenant.infrastructure.mq;

import com.company.alop.tenant.api.event.TenantLifecycleEventPayload;
import com.company.alop.tenant.api.event.TenantRouteChangedEventPayload;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Objects;

/** JSON message converter for Tenant MQ payloads with strict deserialization errors. */
public final class TenantLifecycleMessageConverter {
    private final ObjectMapper objectMapper;

    public TenantLifecycleMessageConverter(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    public byte[] toBytes(TenantLifecycleEventPayload payload) {
        return writeBytes(Objects.requireNonNull(payload, "payload"));
    }

    public byte[] toBytes(TenantRouteChangedEventPayload payload) {
        return writeBytes(Objects.requireNonNull(payload, "payload"));
    }

    public TenantLifecycleEventPayload fromLifecycleBytes(byte[] bytes) {
        return readBytes(bytes, TenantLifecycleEventPayload.class);
    }

    public TenantRouteChangedEventPayload fromRouteChangedBytes(byte[] bytes) {
        return readBytes(bytes, TenantRouteChangedEventPayload.class);
    }

    private byte[] writeBytes(Object payload) {
        try {
            return objectMapper.writeValueAsBytes(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to encode tenant MQ payload", ex);
        }
    }

    private <T> T readBytes(byte[] bytes, Class<T> type) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Tenant MQ payload bytes must not be empty");
        }
        try {
            return objectMapper.readValue(bytes, type);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Failed to decode tenant MQ payload as " + type.getSimpleName(), ex);
        }
    }
}
