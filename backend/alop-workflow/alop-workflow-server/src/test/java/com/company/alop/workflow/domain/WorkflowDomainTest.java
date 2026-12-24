package com.company.alop.workflow.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.workflow.api.enums.ApprovalDecision;
import com.company.alop.workflow.api.enums.WorkflowProcessKey;
import com.company.alop.workflow.api.enums.WorkflowProcessStatus;
import com.company.alop.workflow.api.enums.WorkflowTaskStatus;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalLevel;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicyRule;
import com.company.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import com.company.alop.workflow.domain.model.CompactWorkflowVariables;
import com.company.alop.workflow.domain.model.WorkflowErrors;
import com.company.alop.workflow.domain.policy.ApprovalPolicyResolver;
import com.company.alop.workflow.domain.processdefinition.WorkflowProcessDefinition;
import com.company.alop.workflow.domain.service.WorkflowDomainService;
import com.company.alop.workflow.domain.specification.TaskFilterSpecification;
import com.company.alop.workflow.domain.taskprojection.TaskProjection;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WorkflowDomainTest {

    private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

    @Test
    void approvalPolicyResolvesMatchingRulesAndEnforcesTenantIsolation() {
        ApprovalPolicyRule highRule = new ApprovalPolicyRule(
                ApprovalLevel.HIGH, null, null, List.of("FINANCE_DIRECTOR", "TENANT_ADMIN"), true);
        ApprovalPolicyRule creditRule = new ApprovalPolicyRule(
                null, ApprovalLevel.MEDIUM, "B", List.of("RISK_MANAGER"), false);
        ApprovalPolicy policy = new ApprovalPolicy(
                1L, 10L, WorkflowProcessKey.REFUND_APPROVAL.code(), 2, true, List.of(highRule, creditRule));

        ApprovalPolicyResolver resolver = new ApprovalPolicyResolver();

        CompactWorkflowVariables highVars = new CompactWorkflowVariables(10L, 101L, "HIGH", "LOW", "AAA");
        assertEquals(List.of("FINANCE_DIRECTOR", "TENANT_ADMIN"), resolver.resolveRoles(Optional.of(policy), highVars));
        assertEquals("FINANCE_DIRECTOR", resolver.resolveInitialRole(Optional.of(policy), highVars));

        CompactWorkflowVariables creditVars = new CompactWorkflowVariables(10L, 102L, "LOW", "MEDIUM", "B");
        assertEquals(List.of("RISK_MANAGER"), resolver.resolveRoles(Optional.of(policy), creditVars));

        CompactWorkflowVariables defaultVars = new CompactWorkflowVariables(10L, 103L, "LOW", "LOW", "AAA");
        assertEquals(List.of("TENANT_ADMIN"), resolver.resolveRoles(Optional.of(policy), defaultVars));

        CompactWorkflowVariables otherTenant = new CompactWorkflowVariables(20L, 104L, "HIGH", "LOW", "AAA");
        BusinessException ex = assertThrows(BusinessException.class, () -> policy.resolveApproverRoles(otherTenant));
        assertEquals(WorkflowErrors.TENANT_MISMATCH.code(), ex.error().code());

        policy.deactivate();
        assertEquals(List.of("TENANT_ADMIN"), resolver.resolveRoles(Optional.of(policy), highVars));
    }

    @Test
    void processDefinitionSupportsVersioningAndBusinessTypes() {
        WorkflowProcessDefinition v1 = new WorkflowProcessDefinition(
                1L, 10L, WorkflowProcessKey.AGREEMENT_APPROVAL.code(), 1,
                "Agreement Approval", "processes/agreement-approval-v1.bpmn20.xml", Set.of("AGREEMENT"), true);

        assertTrue(v1.supportsBusinessType("agreement"));
        assertFalse(v1.supportsBusinessType("REFUND"));

        WorkflowProcessDefinition v2 = v1.nextVersion(2L, "processes/agreement-approval-v2.bpmn20.xml");
        assertEquals(2, v2.version());
        assertEquals(v1.processKey(), v2.processKey());
        assertTrue(v2.active());

        v1.deprecate();
        assertFalse(v1.active());

        assertThrows(BusinessException.class, () -> new WorkflowProcessDefinition(
                3L, 10L, "not-a-valid-key", 1, "Bad", "bad.xml", Set.of(), true));
    }

    @Test
    void businessProcessLinkEnforcesTransitionsOptimisticLockAndTenantIsolation() {
        CompactWorkflowVariables vars = new CompactWorkflowVariables(10L, 500L, "MEDIUM", null, "AA");
        BusinessProcessLink link = BusinessProcessLink.start(
                100L, 10L, "wf-10-100", WorkflowProcessKey.ASSET_ENTRY_APPROVAL.code(), 1,
                "ASSET", 500L, 7L, vars, NOW);

        assertEquals(WorkflowProcessStatus.RUNNING, link.status());
        assertEquals(0, link.version());

        BusinessException crossTenant = assertThrows(
                BusinessException.class, () -> link.applyDecision(20L, ApprovalDecision.APPROVED, 0, NOW));
        assertEquals(WorkflowErrors.TENANT_MISMATCH.code(), crossTenant.error().code());

        BusinessException stale = assertThrows(
                BusinessException.class, () -> link.applyDecision(10L, ApprovalDecision.APPROVED, 9, NOW));
        assertEquals(CommonErrors.OPTIMISTIC_LOCK_CONFLICT.code(), stale.error().code());

        link.applyDecision(10L, ApprovalDecision.APPROVED, 0, NOW.plusSeconds(10));
        assertEquals(WorkflowProcessStatus.APPROVED, link.status());
        assertEquals(1, link.version());

        BusinessException invalid = assertThrows(
                BusinessException.class, () -> link.cancel(10L, 1, NOW.plusSeconds(20)));
        assertEquals(WorkflowErrors.INVALID_STATE_TRANSITION.code(), invalid.error().code());
    }

    @Test
    void taskProjectionSupportsDelegationCompletionAndFiltering() {
        TaskProjection task = TaskProjection.createInitial(
                200L, 10L, 100L, WorkflowProcessKey.SPECIAL_PRICE_APPROVAL.code(),
                "QUOTATION", 77L, "SALES_DIRECTOR", NOW);

        TaskFilterSpecification roleFilter = new TaskFilterSpecification(
                10L, WorkflowTaskStatus.PENDING, "sales_director", null,
                WorkflowProcessKey.SPECIAL_PRICE_APPROVAL.code(), "quotation", 77L);
        assertTrue(roleFilter.matches(task));

        TaskFilterSpecification wrongTenant = TaskFilterSpecification.pendingForTenant(20L);
        assertFalse(wrongTenant.matches(task));

        task.delegateTo(10L, 99L, 0);
        assertEquals(WorkflowTaskStatus.DELEGATED, task.status());
        assertEquals(99L, task.assigneeId());
        assertEquals(1, task.version());

        task.complete(10L, 99L, ApprovalDecision.REJECTED, "Margin too low", 1, NOW.plusSeconds(5));
        assertEquals(WorkflowTaskStatus.REJECTED, task.status());
        assertEquals("REJECTED", task.decision());
        assertEquals(2, task.version());

        assertThrows(BusinessException.class, () -> task.cancel(10L, 2, NOW.plusSeconds(10)));
    }

    @Test
    void compactVariablesRejectOversizedValuesAndDomainServiceCreatesEvents() {
        String tooLong = "X".repeat(CompactWorkflowVariables.MAX_LEVEL_LENGTH + 1);
        assertThrows(BusinessException.class, () -> new CompactWorkflowVariables(10L, 1L, tooLong, null, null));

        WorkflowDomainService service = new WorkflowDomainService();
        WorkflowProcessDefinition def = new WorkflowProcessDefinition(
                1L, 10L, WorkflowProcessKey.VALUATION_APPROVAL.code(), 1,
                "Valuation", "processes/valuation.bpmn20.xml", Set.of("ASSET"), true);
        CompactWorkflowVariables vars = new CompactWorkflowVariables(10L, 88L, "HIGH", null, null);

        var started = service.startProcess(10L, 20L, 10L, 3L, "ASSET", 88L, def, Optional.empty(), vars, NOW);
        assertEquals(1, started.events().size());
        assertEquals("TENANT_ADMIN", started.initialTask().assigneeRole());

        var completed = service.completeTask(
                started.link(), started.initialTask(), 10L, 9L, "approved", "ok", 0, NOW.plusSeconds(30));
        assertEquals(WorkflowProcessStatus.APPROVED, completed.link().status());
        assertEquals(2, completed.events().size());
    }
}
