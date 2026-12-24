package com.company.alop.workflow.infrastructure.integration;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.workflow.domain.model.CompactWorkflowVariables;
import com.company.alop.workflow.domain.model.WorkflowErrors;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Objects;

/** Serializes and deserializes {@link CompactWorkflowVariables} enforcing the allowlist contract. */
public final class CompactVariableSerializer {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private CompactVariableSerializer() {}

    public static String toJson(CompactWorkflowVariables variables) {
        Objects.requireNonNull(variables, "variables must not be null");
        try {
            return MAPPER.writeValueAsString(variables.toMap());
        } catch (JsonProcessingException ex) {
            throw new BusinessException(WorkflowErrors.INVALID_VARIABLES, ex);
        }
    }

    public static CompactWorkflowVariables fromJson(String json, long fallbackTenantId, long fallbackBusinessId) {
        if (json == null || json.isBlank()) {
            return new CompactWorkflowVariables(fallbackTenantId, fallbackBusinessId, null, null, null);
        }
        try {
            Map<String, Object> raw = MAPPER.readValue(json, MAP_TYPE);
            for (String key : raw.keySet()) {
                if (!CompactWorkflowVariables.ALLOWED_KEYS.contains(key)) {
                    throw new BusinessException(WorkflowErrors.INVALID_VARIABLES);
                }
            }
            long tenantId = raw.containsKey("tenantId") ? ((Number) raw.get("tenantId")).longValue() : fallbackTenantId;
            long businessId = raw.containsKey("businessId") ? ((Number) raw.get("businessId")).longValue() : fallbackBusinessId;
            String amountLevel = asString(raw.get("amountLevel"));
            String discountLevel = asString(raw.get("discountLevel"));
            String creditLevel = asString(raw.get("creditLevel"));
            return new CompactWorkflowVariables(tenantId, businessId, amountLevel, discountLevel, creditLevel);
        } catch (JsonProcessingException | ClassCastException ex) {
            throw new BusinessException(WorkflowErrors.INVALID_VARIABLES, ex);
        }
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }
}
