package com.company.alop.workflow.infrastructure.persistence.repository;

import com.company.alop.workflow.domain.approvalpolicy.ApprovalLevel;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicyRule;
import com.company.alop.workflow.domain.repository.ApprovalPolicyRepository;
import com.company.alop.workflow.infrastructure.persistence.mapper.WorkflowDomainMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus repository implementation for tenant-isolated {@link ApprovalPolicy} aggregates
 * backed by {@code workflow_approval_policy}.
 */
public final class MyBatisApprovalPolicyRepository implements ApprovalPolicyRepository {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<RulePayload>> RULE_LIST_TYPE = new TypeReference<>() {};

    private final SqlSessionFactory sqlSessionFactory;

    public MyBatisApprovalPolicyRepository(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public ApprovalPolicy save(ApprovalPolicy policy) {
        Objects.requireNonNull(policy, "policy must not be null");
        String rulesJson = toJson(policy.rules());
        try (SqlSession session = sqlSessionFactory.openSession(false)) {
            WorkflowDomainMapper mapper = session.getMapper(WorkflowDomainMapper.class);
            try {
                Map<String, Object> existing = mapper.findApprovalPolicyById(policy.tenantId(), policy.id());
                if (existing == null) {
                    mapper.insertApprovalPolicy(
                            policy.id(),
                            policy.tenantId(),
                            policy.processKey(),
                            policy.version(),
                            policy.active(),
                            rulesJson);
                } else {
                    mapper.updateApprovalPolicy(
                            policy.tenantId(),
                            policy.id(),
                            policy.active(),
                            rulesJson);
                }
                session.commit();
            } catch (RuntimeException ex) {
                session.rollback();
                throw ex;
            }
        }
        return policy;
    }

    @Override
    public Optional<ApprovalPolicy> findActiveByProcessKey(long tenantId, String processKey) {
        if (processKey == null || processKey.isBlank()) {
            return Optional.empty();
        }
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            Map<String, Object> row = session.getMapper(WorkflowDomainMapper.class)
                    .findActiveApprovalPolicyByProcessKey(tenantId, processKey.trim());
            return row == null ? Optional.empty() : Optional.of(fromRow(row));
        }
    }

    private static ApprovalPolicy fromRow(Map<String, Object> row) {
        return new ApprovalPolicy(
                asLong(row, "id"),
                asLong(row, "tenant_id"),
                asString(row, "process_key"),
                asInt(row, "version"),
                asBoolean(row, "active"),
                fromJson(asString(row, "rules_json")));
    }

    private static String toJson(List<ApprovalPolicyRule> rules) {
        List<RulePayload> payloads = rules.stream()
                .map(r -> new RulePayload(
                        r.minAmountLevel() == null ? null : r.minAmountLevel().name(),
                        r.minDiscountLevel() == null ? null : r.minDiscountLevel().name(),
                        r.creditLevel(),
                        r.approverRoles(),
                        r.multiLevelRequired()))
                .toList();
        try {
            return MAPPER.writeValueAsString(payloads);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize approval policy rules", ex);
        }
    }

    private static List<ApprovalPolicyRule> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<RulePayload> payloads = MAPPER.readValue(json, RULE_LIST_TYPE);
            return payloads.stream()
                    .map(p -> new ApprovalPolicyRule(
                            ApprovalLevel.fromRaw(p.minAmountLevel()).orElse(null),
                            ApprovalLevel.fromRaw(p.minDiscountLevel()).orElse(null),
                            p.creditLevel(),
                            p.approverRoles(),
                            p.multiLevelRequired()))
                    .toList();
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize approval policy rules", ex);
        }
    }

    private record RulePayload(
            String minAmountLevel,
            String minDiscountLevel,
            String creditLevel,
            List<String> approverRoles,
            boolean multiLevelRequired) {}

    private static Object col(Map<String, Object> row, String key) {
        return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
    }

    private static long asLong(Map<String, Object> row, String key) {
        return ((Number) col(row, key)).longValue();
    }

    private static int asInt(Map<String, Object> row, String key) {
        return ((Number) col(row, key)).intValue();
    }

    private static String asString(Map<String, Object> row, String key) {
        Object value = col(row, key);
        return value == null ? null : value.toString();
    }

    private static boolean asBoolean(Map<String, Object> row, String key) {
        Object value = col(row, key);
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof Number n) {
            return n.intValue() != 0;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }
}
