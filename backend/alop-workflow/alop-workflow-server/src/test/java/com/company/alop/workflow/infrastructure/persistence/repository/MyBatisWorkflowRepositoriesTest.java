package com.company.alop.workflow.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.workflow.api.enums.ApprovalDecision;
import com.company.alop.workflow.api.enums.WorkflowProcessStatus;
import com.company.alop.workflow.api.enums.WorkflowTaskStatus;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalLevel;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicyRule;
import com.company.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import com.company.alop.workflow.domain.model.CompactWorkflowVariables;
import com.company.alop.workflow.domain.processdefinition.WorkflowProcessDefinition;
import com.company.alop.workflow.domain.specification.TaskFilterSpecification;
import com.company.alop.workflow.domain.taskprojection.TaskProjection;
import com.company.alop.workflow.infrastructure.persistence.mapper.WorkflowDomainMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * H2 MySQL-mode integration test verifying {@link MyBatisBusinessProcessLinkRepository},
 * {@link MyBatisTaskProjectionRepository}, {@link MyBatisProcessDefinitionRepository},
 * and {@link MyBatisApprovalPolicyRepository}.
 */
class MyBatisWorkflowRepositoriesTest {

    private static final Instant T0 = Instant.parse("2026-12-23T05:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-23T05:05:00Z");
    private static final Instant T2 = Instant.parse("2026-12-23T05:10:00Z");

    private SqlSessionFactory sqlSessionFactory;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL(
                "jdbc:h2:mem:wf_repo_"
                        + UUID.randomUUID().toString().replace("-", "")
                        + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");

        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            st.execute(
                    "CREATE TABLE workflow_instance ("
                            + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, instance_id VARCHAR(128) NOT NULL, "
                            + "process_key VARCHAR(128) NOT NULL, process_version INT NOT NULL, "
                            + "business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, "
                            + "starter_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, "
                            + "variables_json TEXT NOT NULL, version INT NOT NULL, "
                            + "started_at TIMESTAMP NOT NULL, completed_at TIMESTAMP NULL)");
            st.execute(
                    "CREATE TABLE workflow_task ("
                            + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, workflow_instance_id BIGINT NOT NULL, "
                            + "task_key VARCHAR(64) NOT NULL, task_name VARCHAR(128) NOT NULL, "
                            + "assignee_role VARCHAR(64) NOT NULL, assignee_id BIGINT NULL, "
                            + "status VARCHAR(32) NOT NULL, decision VARCHAR(32) NULL, "
                            + "comment VARCHAR(512) NULL, version INT NOT NULL, "
                            + "created_at TIMESTAMP NOT NULL, completed_at TIMESTAMP NULL)");
        }

        Path extensionSql = locateExtensionSql();
        executeSqlScript(ds, extensionSql);

        sqlSessionFactory = MybatisSqlSessionFactoryHelper.build(
                ds, List.of(WorkflowDomainMapper.class), List.of("mapper/WorkflowDomainMapper.xml"));
    }

    @Test
    void businessProcessLinkRepositorySupportsCrudFindByInstanceIdCasAndTenantIsolation() {
        MyBatisBusinessProcessLinkRepository repo = new MyBatisBusinessProcessLinkRepository(sqlSessionFactory);

        CompactWorkflowVariables vars = new CompactWorkflowVariables(10L, 1001L, "HIGH", "LOW", "AAA");
        BusinessProcessLink link = BusinessProcessLink.start(
                100L, 10L, "wf-10-100", "asset-entry-approval", 1,
                "ASSET", 1001L, 7L, vars, T0);
        repo.save(link);

        // Tenant 10 lookups succeed with full variable & timestamp fidelity
        BusinessProcessLink byId = repo.findById(10L, 100L).orElseThrow();
        assertEquals("wf-10-100", byId.instanceId());
        assertEquals(WorkflowProcessStatus.RUNNING, byId.status());
        assertEquals("HIGH", byId.variables().amountLevel());
        assertEquals("AAA", byId.variables().creditLevel());
        assertEquals(0, byId.version());
        assertEquals(T0, byId.startedAt());

        BusinessProcessLink byInstanceId = repo.findByInstanceId(10L, "wf-10-100").orElseThrow();
        assertEquals(100L, byInstanceId.id());

        BusinessProcessLink byBusiness = repo.findByBusiness(10L, "ASSET", 1001L).orElseThrow();
        assertEquals(100L, byBusiness.id());

        // Blank instanceId returns empty
        assertTrue(repo.findByInstanceId(10L, "   ").isEmpty());

        // Tenant isolation: tenant 20 cannot see tenant 10's instance
        assertTrue(repo.findById(20L, 100L).isEmpty());
        assertTrue(repo.findByInstanceId(20L, "wf-10-100").isEmpty());
        assertTrue(repo.findByBusiness(20L, "ASSET", 1001L).isEmpty());

        // Optimistic CAS transition (version 0 -> 1)
        byId.applyDecision(10L, ApprovalDecision.APPROVED, 0, T1);
        repo.save(byId);

        BusinessProcessLink updated = repo.findById(10L, 100L).orElseThrow();
        assertEquals(WorkflowProcessStatus.APPROVED, updated.status());
        assertEquals(1, updated.version());
        assertEquals(T1, updated.completedAt());

        // Stale CAS save fails with OPTIMISTIC_LOCK_CONFLICT
        BusinessException conflict = assertThrows(BusinessException.class, () -> repo.save(byId));
        assertEquals(CommonErrors.OPTIMISTIC_LOCK_CONFLICT, conflict.error());

        // Wrong tenant cannot mutate existing row via CAS
        CompactWorkflowVariables spoofVars = new CompactWorkflowVariables(20L, 1001L, "LOW", null, null);
        BusinessProcessLink spoof = new BusinessProcessLink(
                100L, 20L, "wf-10-100", "asset-entry-approval", 1,
                "ASSET", 1001L, 7L, spoofVars, WorkflowProcessStatus.CANCELLED, 2, T0, T2);
        assertThrows(RuntimeException.class, () -> repo.save(spoof));
        assertEquals(WorkflowProcessStatus.APPROVED, repo.findById(10L, 100L).orElseThrow().status());
    }

    @Test
    void taskProjectionRepositorySupportsCrudFiltersCasAndTenantIsolation() {
        MyBatisBusinessProcessLinkRepository linkRepo = new MyBatisBusinessProcessLinkRepository(sqlSessionFactory);
        MyBatisTaskProjectionRepository taskRepo = new MyBatisTaskProjectionRepository(sqlSessionFactory);

        linkRepo.save(BusinessProcessLink.start(
                200L, 10L, "wf-10-200", "agreement-approval", 1,
                "AGREEMENT", 2001L, 5L,
                new CompactWorkflowVariables(10L, 2001L, "MEDIUM", null, null), T0));
        linkRepo.save(BusinessProcessLink.start(
                201L, 20L, "wf-20-201", "refund-approval", 1,
                "REFUND", 2002L, 6L,
                new CompactWorkflowVariables(20L, 2002L, "HIGH", null, null), T0));

        TaskProjection t1 = TaskProjection.createInitial(
                300L, 10L, 200L, "agreement-approval", "AGREEMENT", 2001L, "FINANCE_MANAGER", T0);
        TaskProjection t2 = TaskProjection.createInitial(
                301L, 20L, 201L, "refund-approval", "REFUND", 2002L, "TENANT_ADMIN", T0);
        taskRepo.save(t1);
        taskRepo.save(t2);

        // Tenant isolation on findById and listPendingByTenant
        TaskProjection loaded = taskRepo.findById(10L, 300L).orElseThrow();
        assertEquals("agreement-approval", loaded.processKey());
        assertEquals("AGREEMENT", loaded.businessType());
        assertEquals(2001L, loaded.businessId());
        assertEquals(WorkflowTaskStatus.PENDING, loaded.status());
        assertTrue(taskRepo.findById(20L, 300L).isEmpty());
        assertEquals(1, taskRepo.listPendingByTenant(10L).size());
        assertEquals(300L, taskRepo.listPendingByTenant(10L).get(0).id());
        assertEquals(301L, taskRepo.listPendingByTenant(20L).get(0).id());

        // Dynamic filter matching (case-insensitive assigneeRole and businessType)
        TaskFilterSpecification matchingFilter = new TaskFilterSpecification(
                10L, WorkflowTaskStatus.PENDING, "finance_manager", null,
                "agreement-approval", "agreement", 2001L);
        assertEquals(1, taskRepo.findByFilter(matchingFilter).size());

        TaskFilterSpecification wrongTenantFilter = new TaskFilterSpecification(
                20L, WorkflowTaskStatus.PENDING, "FINANCE_MANAGER", null,
                "agreement-approval", "AGREEMENT", 2001L);
        assertTrue(taskRepo.findByFilter(wrongTenantFilter).isEmpty());

        // Optimistic CAS delegate (0 -> 1)
        loaded.delegateTo(10L, 99L, 0);
        taskRepo.save(loaded);
        TaskProjection delegated = taskRepo.findById(10L, 300L).orElseThrow();
        assertEquals(WorkflowTaskStatus.DELEGATED, delegated.status());
        assertEquals(99L, delegated.assigneeId());
        assertEquals(1, delegated.version());

        // Stale CAS fails
        BusinessException conflict = assertThrows(BusinessException.class, () -> taskRepo.save(loaded));
        assertEquals(CommonErrors.OPTIMISTIC_LOCK_CONFLICT, conflict.error());

        // Optimistic CAS complete (1 -> 2)
        delegated.complete(10L, 99L, ApprovalDecision.APPROVED, "Looks good", 1, T1);
        taskRepo.save(delegated);
        TaskProjection completed = taskRepo.findById(10L, 300L).orElseThrow();
        assertEquals(WorkflowTaskStatus.APPROVED, completed.status());
        assertEquals("APPROVED", completed.decision());
        assertEquals("Looks good", completed.comment());
        assertEquals(2, completed.version());
        assertEquals(T1, completed.completedAt());
        assertTrue(taskRepo.listPendingByTenant(10L).isEmpty());
    }

    @Test
    void processDefinitionRepositorySupportsDefaultsVersioningUpdateAndTenantIsolation() {
        MyBatisProcessDefinitionRepository repo = new MyBatisProcessDefinitionRepository(sqlSessionFactory);

        // Platform default (tenantId = 0)
        WorkflowProcessDefinition defaultV1 = new WorkflowProcessDefinition(
                1L, 0L, "agreement-approval", 1, "Agreement Approval Default",
                "processes/agreement-approval.bpmn20.xml", Set.of("AGREEMENT"), true);
        repo.save(defaultV1);

        // Both tenants fall back to platform default
        assertEquals(1L, repo.findLatestActive(10L, "agreement-approval").orElseThrow().id());
        assertEquals(1L, repo.findLatestActive(20L, "agreement-approval").orElseThrow().id());
        assertEquals(1L, repo.findByKeyAndVersion(10L, "agreement-approval", 1).orElseThrow().id());

        // Tenant 10 overrides with v2
        WorkflowProcessDefinition tenant10V2 = new WorkflowProcessDefinition(
                2L, 10L, "agreement-approval", 2, "Agreement Approval T10",
                "processes/t10/agreement-approval-v2.bpmn20.xml", Set.of("AGREEMENT", "CONTRACT"), true);
        repo.save(tenant10V2);

        WorkflowProcessDefinition t10Latest = repo.findLatestActive(10L, "agreement-approval").orElseThrow();
        assertEquals(2L, t10Latest.id());
        assertEquals(2, t10Latest.version());
        assertEquals(Set.of("AGREEMENT", "CONTRACT"), t10Latest.allowedBusinessTypes());

        // Tenant 20 still isolated to platform default
        assertEquals(1L, repo.findLatestActive(20L, "agreement-approval").orElseThrow().id());
        assertTrue(repo.findByKeyAndVersion(20L, "agreement-approval", 2).isEmpty());

        // Deprecate tenant 10 v2 -> falls back to active platform default
        tenant10V2.deprecate();
        repo.save(tenant10V2);
        assertEquals(1L, repo.findLatestActive(10L, "agreement-approval").orElseThrow().id());
        assertFalse(repo.findByKeyAndVersion(10L, "agreement-approval", 2).orElseThrow().active());
    }

    @Test
    void approvalPolicyRepositorySupportsCrudRulesRoundTripVersioningAndTenantIsolation() {
        MyBatisApprovalPolicyRepository repo = new MyBatisApprovalPolicyRepository(sqlSessionFactory);

        ApprovalPolicyRule r1 = new ApprovalPolicyRule(
                ApprovalLevel.HIGH, ApprovalLevel.MEDIUM, "AAA",
                List.of("FINANCE_MANAGER", "CFO"), true);
        ApprovalPolicyRule r2 = new ApprovalPolicyRule(
                ApprovalLevel.LOW, null, null,
                List.of("TENANT_ADMIN"), false);

        ApprovalPolicy v1 = new ApprovalPolicy(10L, 10L, "special-price-approval", 1, true, List.of(r2));
        ApprovalPolicy v2 = new ApprovalPolicy(11L, 10L, "special-price-approval", 2, true, List.of(r1, r2));
        repo.save(v1);
        repo.save(v2);

        // Tenant 10 gets highest active version (v2) with exact rule round-trip
        ApprovalPolicy latest = repo.findActiveByProcessKey(10L, "special-price-approval").orElseThrow();
        assertEquals(11L, latest.id());
        assertEquals(2, latest.version());
        assertEquals(2, latest.rules().size());
        assertEquals(ApprovalLevel.HIGH, latest.rules().get(0).minAmountLevel());
        assertEquals(ApprovalLevel.MEDIUM, latest.rules().get(0).minDiscountLevel());
        assertEquals("AAA", latest.rules().get(0).creditLevel());
        assertEquals(List.of("FINANCE_MANAGER", "CFO"), latest.rules().get(0).approverRoles());
        assertTrue(latest.rules().get(0).multiLevelRequired());

        // Tenant isolation: tenant 20 sees nothing
        assertTrue(repo.findActiveByProcessKey(20L, "special-price-approval").isEmpty());

        // Deactivate v2 -> falls back to active v1
        latest.deactivate();
        repo.save(latest);
        ApprovalPolicy afterDeactivate = repo.findActiveByProcessKey(10L, "special-price-approval").orElseThrow();
        assertNotNull(afterDeactivate);
        assertEquals(10L, afterDeactivate.id());
        assertEquals(1, afterDeactivate.version());
    }

    private static Path locateExtensionSql() {
        Path current = Path.of("").toAbsolutePath().normalize();
        Path relative = Path.of("src/main/resources/db/extensions/V100__workflow_domain_extension.sql");
        if (Files.isRegularFile(current.resolve(relative))) {
            return current.resolve(relative);
        }
        Path fromRoot = Path.of(
                "backend/alop-workflow/alop-workflow-server/src/main/resources/db/extensions/V100__workflow_domain_extension.sql");
        while (current != null) {
            if (Files.isRegularFile(current.resolve(fromRoot))) {
                return current.resolve(fromRoot);
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Could not locate V100__workflow_domain_extension.sql");
    }

    private static void executeSqlScript(JdbcDataSource ds, Path scriptPath) throws Exception {
        String sql = Files.readString(scriptPath, StandardCharsets.UTF_8).lines()
                .filter(line -> !line.stripLeading().startsWith("--"))
                .reduce("", (a, b) -> a + "\n" + b);
        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            for (String rawStatement : sql.split(";")) {
                String cleaned = rawStatement.strip();
                if (!cleaned.isEmpty()) {
                    st.execute(cleaned);
                }
            }
        }
    }
}
