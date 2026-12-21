package com.company.alop.framework.mq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Map;

/**
 * Parsed event envelope plus its raw JSON. Envelope identity is validated before
 * any Inbox work; AMQP headers must agree with the body.
 */
public final class RabbitEventEnvelope {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String eventId;
    private final String eventType;
    private final String eventVersion;
    private final long tenantId;
    private final long aggregateVersion;
    private final String json;

    private RabbitEventEnvelope(String eventId, String eventType, String eventVersion,
            long tenantId, long aggregateVersion, String json) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.eventVersion = eventVersion;
        this.tenantId = tenantId;
        this.aggregateVersion = aggregateVersion;
        this.json = json;
    }

    public static RabbitEventEnvelope parse(byte[] body) throws IOException {
        if (body == null || body.length == 0) {
            throw new IOException("Empty event body");
        }
        JsonNode root;
        try {
            root = JSON.readTree(body);
        } catch (IOException invalid) {
            throw new IOException("Invalid event JSON", invalid);
        }
        if (root == null || !root.isObject()) {
            throw new IOException("Event envelope must be a JSON object");
        }
        String eventId = requiredText(root, "eventId");
        String eventType = requiredText(root, "eventType");
        String eventVersion = requiredText(root, "eventVersion");
        long tenantId = positiveTenantId(root.path("tenantId"));
        JsonNode versionNode = root.path("aggregateVersion");
        if (!versionNode.isIntegralNumber() || !versionNode.canConvertToLong()
                || versionNode.longValue() < 0) {
            throw new IOException("Envelope aggregateVersion must be a non-negative integer");
        }
        return new RabbitEventEnvelope(eventId, eventType, eventVersion, tenantId,
                versionNode.longValue(), root.toString());
    }

    public void checkHeaders(Map<String, Object> headers) throws IOException {
        if (headers == null) {
            throw new IOException("AMQP headers are required");
        }
        requireHeader(headers, "eventId", eventId);
        requireHeader(headers, "eventType", eventType);
        requireHeader(headers, "eventVersion", eventVersion);
        requireHeader(headers, "tenantId", Long.toString(tenantId));
    }

    public String eventId() {
        return eventId;
    }

    public String eventType() {
        return eventType;
    }

    public String eventVersion() {
        return eventVersion;
    }

    public long tenantId() {
        return tenantId;
    }

    public long aggregateVersion() {
        return aggregateVersion;
    }

    public String json() {
        return json;
    }

    private static String requiredText(JsonNode root, String field) throws IOException {
        JsonNode value = root.path(field);
        if (!value.isTextual() || value.textValue().isBlank() || value.textValue().length() > 128) {
            throw new IOException("Envelope " + field + " is invalid");
        }
        return value.textValue();
    }

    private static long positiveTenantId(JsonNode value) throws IOException {
        if (!value.isTextual() || !value.textValue().matches("[1-9][0-9]*")) {
            throw new IOException("Envelope tenantId must be a positive numeric string");
        }
        try {
            long tenantId = Long.parseLong(value.textValue());
            if (tenantId <= 0) {
                throw new IOException("Envelope tenantId must be positive");
            }
            return tenantId;
        } catch (NumberFormatException invalid) {
            throw new IOException("Envelope tenantId is out of range", invalid);
        }
    }

    private static void requireHeader(Map<String, Object> headers, String name, String expected)
            throws IOException {
        Object actual = headers.get(name);
        if (actual == null || !expected.equals(String.valueOf(actual))) {
            throw new IOException("AMQP header does not match envelope: " + name);
        }
    }
}
