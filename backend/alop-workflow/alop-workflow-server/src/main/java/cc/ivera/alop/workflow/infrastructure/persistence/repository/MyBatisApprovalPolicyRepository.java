package cc.ivera.alop.workflow.infrastructure.persistence.repository;

import cc.ivera.alop.workflow.domain.approvalpolicy.ApprovalLevel;
import cc.ivera.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import cc.ivera.alop.workflow.domain.approvalpolicy.ApprovalPolicyRule;
import cc.ivera.alop.workflow.domain.repository.ApprovalPolicyRepository;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.ApprovalPolicyRowEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.mapper.WorkflowDomainMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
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
                ApprovalPolicyRowEntity existing = mapper.findApprovalPolicyById(policy.tenantId(), policy.id());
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
            ApprovalPolicyRowEntity row = session.getMapper(WorkflowDomainMapper.class)
                    .findActiveApprovalPolicyByProcessKey(tenantId, processKey.trim());
            return row == null ? Optional.empty() : Optional.of(fromRow(row));
        }
    }

    private static ApprovalPolicy fromRow(ApprovalPolicyRowEntity row) {
        return new ApprovalPolicy(
                row.getId(),
                row.getTenantId(),
                row.getProcessKey(),
                row.getVersion(),
                Boolean.TRUE.equals(row.getActive()),
                fromJson(row.getRulesJson()));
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
}
