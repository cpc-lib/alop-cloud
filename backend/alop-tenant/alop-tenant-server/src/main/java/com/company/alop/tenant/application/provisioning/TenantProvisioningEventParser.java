package com.company.alop.tenant.application.provisioning;

import com.company.alop.framework.mq.RabbitEventEnvelope;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Set;

/** Strict parsing for IAM provisioning completion/failure events addressed to Tenant. */
public final class TenantProvisioningEventParser {
    public static final String COMPLETED = "iam.tenant.provisioning.completed.v1";
    public static final String FAILED = "iam.tenant.provisioning.failed.v1";
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    private static final Set<String> ENVELOPE_FIELDS = Set.of("eventId", "eventType", "eventVersion",
            "tenantId", "aggregateType", "aggregateId", "aggregateVersion", "traceId",
            "correlationId", "occurredAt", "data");
    private static final Set<String> COMPLETED_FIELDS = Set.of("tenantId", "adminUserId",
            "membershipId", "adminRoleId", "tenantCreateRequestId");
    private static final Set<String> FAILED_FIELDS = Set.of("tenantId", "adminUserId",
            "tenantCreateRequestId", "errorCode", "retryable");

    public record Completed(long tenantId, long adminUserId, String requestId, String traceId,
            String correlationId, boolean valid) {
    }

    public record Failed(long tenantId, String requestId, String traceId, String errorCode,
            boolean valid) {
    }

    public void validateRawJson(byte[] rawBody) {
        if (rawBody == null || rawBody.length == 0) {
            throw new IllegalArgumentException("Empty provisioning event body");
        }
        try {
            JsonNode parsed = JSON.readTree(rawBody);
            if (parsed == null || !parsed.isObject()) {
                throw new IllegalArgumentException("Provisioning event must be a JSON object");
            }
        } catch (IOException invalid) {
            throw new IllegalArgumentException("Invalid or duplicate-key provisioning event JSON", invalid);
        }
    }

    public Completed parseCompleted(RabbitEventEnvelope envelope) {
        JsonNode root = root(envelope);
        JsonNode data = root.path("data");
        if (!positiveId(root.path("tenantId")) || root.path("tenantId").asLong() != envelope.tenantId()
                || !text(data.path("tenantCreateRequestId")) || !text(root.path("traceId"))) {
            throw new IllegalArgumentException("Unaddressable completion event");
        }
        JsonNode correlation = root.path("correlationId");
        String correlationId = text(correlation) ? correlation.textValue() : null;
        boolean valid = only(root, ENVELOPE_FIELDS) && only(data, COMPLETED_FIELDS)
                && COMPLETED.equals(root.path("eventType").asText())
                && "1.0".equals(root.path("eventVersion").asText())
                && "Tenant".equals(root.path("aggregateType").asText())
                && root.path("tenantId").equals(root.path("aggregateId"))
                && root.path("tenantId").equals(data.path("tenantId"))
                && positiveLong(data.path("adminUserId"))
                && positiveLong(data.path("membershipId"))
                && positiveLong(data.path("adminRoleId"))
                && (!root.has("correlationId") || correlation.isNull() || correlation.isTextual())
                && nonNegativeLong(root.path("aggregateVersion"))
                && validOccurredAt(root.path("occurredAt"));
        long adminUserId = positiveLong(data.path("adminUserId"))
                ? data.path("adminUserId").longValue() : 0L;
        return new Completed(envelope.tenantId(), adminUserId,
                data.path("tenantCreateRequestId").textValue(), root.path("traceId").textValue(),
                correlationId, valid);
    }

    public Failed parseFailed(RabbitEventEnvelope envelope) {
        JsonNode root = root(envelope);
        JsonNode data = root.path("data");
        if (!positiveId(root.path("tenantId")) || root.path("tenantId").asLong() != envelope.tenantId()
                || !text(data.path("tenantCreateRequestId")) || !text(root.path("traceId"))) {
            throw new IllegalArgumentException("Unaddressable failure event");
        }
        JsonNode correlation = root.path("correlationId");
        boolean valid = only(root, ENVELOPE_FIELDS) && only(data, FAILED_FIELDS)
                && FAILED.equals(root.path("eventType").asText())
                && "1.0".equals(root.path("eventVersion").asText())
                && "Tenant".equals(root.path("aggregateType").asText())
                && root.path("tenantId").equals(root.path("aggregateId"))
                && root.path("tenantId").equals(data.path("tenantId"))
                && positiveLong(data.path("adminUserId"))
                && text(data.path("errorCode")) && data.path("errorCode").textValue().length() <= 128
                && data.path("retryable").isBoolean()
                && (!root.has("correlationId") || correlation.isNull() || correlation.isTextual())
                && nonNegativeLong(root.path("aggregateVersion"))
                && validOccurredAt(root.path("occurredAt"));
        return new Failed(envelope.tenantId(), data.path("tenantCreateRequestId").textValue(),
                root.path("traceId").textValue(),
                text(data.path("errorCode")) ? data.path("errorCode").textValue() : null, valid);
    }

    private static JsonNode root(RabbitEventEnvelope envelope) {
        try {
            return JSON.readTree(envelope.json());
        } catch (IOException invalid) {
            throw new IllegalArgumentException("Invalid provisioning event", invalid);
        }
    }

    private static boolean validOccurredAt(JsonNode node) {
        if (!text(node)) return false;
        try {
            OffsetDateTime.parse(node.textValue());
            return true;
        } catch (java.time.format.DateTimeParseException invalid) {
            return false;
        }
    }

    private static boolean only(JsonNode node, Set<String> fields) {
        if (!node.isObject()) return false;
        var names = node.fieldNames();
        while (names.hasNext()) if (!fields.contains(names.next())) return false;
        return true;
    }

    private static boolean text(JsonNode node) {
        return node.isTextual() && !node.textValue().isBlank();
    }

    private static boolean positiveLong(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToLong() && node.longValue() > 0;
    }

    private static boolean nonNegativeLong(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToLong() && node.longValue() >= 0;
    }

    private static boolean positiveId(JsonNode node) {
        if (!node.isTextual() || !node.textValue().matches("[1-9][0-9]*")) return false;
        try {
            return Long.parseLong(node.textValue()) > 0;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }
}
