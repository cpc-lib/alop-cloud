package com.company.alop.workflow.domain.model;

import com.company.alop.framework.common.error.BusinessException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Compact workflow variables mandated by {@code spec/alop-v7.0/06-workflow/workflow-spec.md}.
 * Only {@code tenantId}, {@code businessId}, {@code amountLevel}, {@code discountLevel}, and
 * {@code creditLevel} are permitted — never full business aggregate JSON.
 */
public record CompactWorkflowVariables(
        long tenantId,
        long businessId,
        String amountLevel,
        String discountLevel,
        String creditLevel) {

    public static final Set<String> ALLOWED_KEYS = Set.of(
            "tenantId", "businessId", "amountLevel", "discountLevel", "creditLevel");

    public static final int MAX_LEVEL_LENGTH = 32;

    public CompactWorkflowVariables {
        if (tenantId <= 0 || businessId <= 0) {
            throw new BusinessException(WorkflowErrors.INVALID_VARIABLES);
        }
        amountLevel = normalizeOptional(amountLevel);
        discountLevel = normalizeOptional(discountLevel);
        creditLevel = normalizeOptional(creditLevel);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("tenantId", tenantId);
        map.put("businessId", businessId);
        if (amountLevel != null) {
            map.put("amountLevel", amountLevel);
        }
        if (discountLevel != null) {
            map.put("discountLevel", discountLevel);
        }
        if (creditLevel != null) {
            map.put("creditLevel", creditLevel);
        }
        return Collections.unmodifiableMap(map);
    }

    private static String normalizeOptional(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_LEVEL_LENGTH) {
            throw new BusinessException(WorkflowErrors.INVALID_VARIABLES);
        }
        return trimmed;
    }
}
