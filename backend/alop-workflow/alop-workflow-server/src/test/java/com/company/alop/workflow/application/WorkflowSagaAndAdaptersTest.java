package com.company.alop.workflow.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.workflow.api.enums.WorkflowProcessKey;
import com.company.alop.workflow.api.enums.WorkflowProcessStatus;
import com.company.alop.workflow.api.enums.WorkflowTaskStatus;
import com.company.alop.workflow.application.assembler.WorkflowAssembler;
import com.company.alop.workflow.application.command.CancelWorkflowCommand;
import com.company.alop.workflow.application.command.CompleteWorkflowTaskCommand;
import com.company.alop.workflow.application.command.StartWorkflowCommand;
import com.company.alop.workflow.application.query.GetWorkflowInstanceQuery;
import com.company.alop.workflow.application.query.ListPendingTasksQuery;
import com.company.alop.workflow.application.saga.WorkflowApprovalSaga;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalLevel;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicyRule;
import com.company.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import com.company.alop.workflow.domain.event.ProcessLinkStartedDomainEvent;
import com.company.alop.workflow.domain.model.CompactWorkflowVariables;
import com.company.alop.workflow.domain.model.WorkflowErrors;
import com.company.alop.workflow.domain.repository.BusinessProcessLinkRepository;
import com.company.alop.workflow.domain.service.WorkflowDomainService;
import com.company.alop.workflow.infrastructure.integration.CompactVariableSerializer;
import com.company.alop.workflow.infrastructure.mq.InMemoryWorkflowEventPublisher;
import com.company.alop.workflow.infrastructure.persistence.converter.WorkflowPersistenceConverter;
import com.company.alop.workflow.infrastructure.persistence.entity.WorkflowInstanceEntity;
import com.company.alop.workflow.infrastructure.persistence.repository.InMemoryApprovalPolicyRepository;
import com.company.alop.workflow.infrastructure.persistence.repository.InMemoryProcessDefinitionRepository;
import com.company.alop.workflow.infrastructure.persistence.repository.InMemoryTaskProjectionRepository;
import com.company.alop.workflow.interfaces.mq.WorkflowEventConsumer;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class WorkflowSagaAndAdaptersTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-23T05:30:00Z");

    @Test
    void sagaExecutesStartCompleteCancelAndPublishesEvents() {
        var defRepo = InMemoryProcessDefinitionRepository.withCanonicalDefaults();
        var policyRepo = new InMemoryApprovalPolicyRepository();
        policyRepo.save(new ApprovalPolicy(
                1L, 10L, WorkflowProcessKey.REFUND_APPROVAL.code(), 1, true,
                List.of(new ApprovalPolicyRule(
                        ApprovalLevel.HIGH, null, null, List.of("FINANCE_HEAD"), false))));
        var linkRepo = new InMemoryLinkRepository();
        var taskRepo = new InMemoryTaskProjectionRepository();
        var publisher = new InMemoryWorkflowEventPublisher();
        var ids = new AtomicLong(1000L);

        WorkflowApprovalSaga saga = new WorkflowApprovalSaga(
                new WorkflowDomainService(),
                defRepo,
                policyRepo,
                linkRepo,
                taskRepo,
                publisher::publish,
                ids::incrementAndGet,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        var started = saga.start(new StartWorkflowCommand(
                10L, 1L, WorkflowProcessKey.REFUND_APPROVAL.code(), 1, "REFUND", 55L, "HIGH", null, null));
        assertEquals("FINANCE_HEAD", started.initialTask().assigneeRole());
        assertEquals(1, taskRepo.listPendingByTenant(10L).size());
        assertEquals(0, taskRepo.listPendingByTenant(20L).size());

        var instanceDto = WorkflowAssembler.toDto(started.link());
        assertEquals(10L, instanceDto.tenantId());
        assertEquals("RUNNING", instanceDto.status());

        var startedEvent = (ProcessLinkStartedDomainEvent) publisher.eventsForTenant(10L).get(0);
        assertEquals("REFUND", WorkflowAssembler.toIntegrationEvent(startedEvent).businessType());

        var completed = saga.completeTask(new CompleteWorkflowTaskCommand(
                10L, 9L, started.initialTask().id(), "APPROVED", "Verified", 0));
        assertEquals(WorkflowProcessStatus.APPROVED, completed.link().status());
        assertEquals(0, taskRepo.listPendingByTenant(10L).size());
        assertEquals(3, publisher.eventsForTenant(10L).size());

        // Start another instance and cancel it
        var second = saga.start(new StartWorkflowCommand(
                10L, 1L, WorkflowProcessKey.AGREEMENT_APPROVAL.code(), 1, "AGREEMENT", 99L, "LOW", null, null));
        var cancelled = saga.cancel(new CancelWorkflowCommand(10L, 1L, second.link().id(), 0, "Withdrawn"));
        assertEquals(WorkflowProcessStatus.CANCELLED, cancelled.status());
        assertEquals(WorkflowTaskStatus.CANCELLED,
                taskRepo.findById(10L, second.initialTask().id()).orElseThrow().status());

        // Query validations
        assertEquals(10L, new GetWorkflowInstanceQuery(10L, " REFUND ", 55L).tenantId());
        assertEquals(10L, ListPendingTasksQuery.allForTenant(10L).tenantId());
    }

    @Test
    void eventConsumerDeduplicatesByEventIdAndConsumerGroup() {
        var defRepo = InMemoryProcessDefinitionRepository.withCanonicalDefaults();
        var policyRepo = new InMemoryApprovalPolicyRepository();
        var linkRepo = new InMemoryLinkRepository();
        var taskRepo = new InMemoryTaskProjectionRepository();
        var publisher = new InMemoryWorkflowEventPublisher();
        var ids = new AtomicLong(2000L);

        WorkflowApprovalSaga saga = new WorkflowApprovalSaga(
                new WorkflowDomainService(),
                defRepo,
                policyRepo,
                linkRepo,
                taskRepo,
                publisher::publish,
                ids::incrementAndGet,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        WorkflowEventConsumer consumer = new WorkflowEventConsumer(saga, "wf-cmd-group");
        StartWorkflowCommand cmd = new StartWorkflowCommand(
                10L, 1L, WorkflowProcessKey.ASSET_ENTRY_APPROVAL.code(), 1, "ASSET", 301L, "LOW", null, null);

        assertTrue(consumer.onStartRequested("evt-1", cmd));
        assertFalse(consumer.onStartRequested("evt-1", cmd));
        assertEquals(1, taskRepo.listPendingByTenant(10L).size());
    }

    @Test
    void compactVariableSerializerAndPersistenceConverterRoundTrip() {
        CompactWorkflowVariables vars = new CompactWorkflowVariables(10L, 42L, "HIGH", "LOW", "AA");
        String json = CompactVariableSerializer.toJson(vars);
        CompactWorkflowVariables parsed = CompactVariableSerializer.fromJson(json, 10L, 42L);
        assertEquals(vars, parsed);

        BusinessException forbidden = assertThrows(
                BusinessException.class,
                () -> CompactVariableSerializer.fromJson("{\"tenantId\":10,\"businessId\":42,\"payload\":\"big\"}", 10L, 42L));
        assertEquals(WorkflowErrors.INVALID_VARIABLES.code(), forbidden.error().code());

        BusinessProcessLink link = BusinessProcessLink.start(
                7L, 10L, "wf-10-7", WorkflowProcessKey.FINANCE_ADJUSTMENT_APPROVAL.code(), 1,
                "ADJUSTMENT", 42L, 3L, vars, FIXED_TIME);
        WorkflowInstanceEntity entity = WorkflowPersistenceConverter.toEntity(link);
        BusinessProcessLink restored = WorkflowPersistenceConverter.toDomain(entity);

        assertEquals(link.id(), restored.id());
        assertEquals(link.tenantId(), restored.tenantId());
        assertEquals(link.variables(), restored.variables());
        assertEquals(link.status(), restored.status());
    }

    private static final class InMemoryLinkRepository implements BusinessProcessLinkRepository {
        private final Map<Long, BusinessProcessLink> store = new ConcurrentHashMap<>();

        @Override
        public BusinessProcessLink save(BusinessProcessLink link) {
            store.put(link.id(), link);
            return link;
        }

        @Override
        public Optional<BusinessProcessLink> findById(long tenantId, long id) {
            BusinessProcessLink link = store.get(id);
            return (link != null && link.tenantId() == tenantId) ? Optional.of(link) : Optional.empty();
        }

        @Override
        public Optional<BusinessProcessLink> findByInstanceId(long tenantId, String instanceId) {
            return store.values().stream()
                    .filter(l -> l.tenantId() == tenantId && l.instanceId().equals(instanceId))
                    .findFirst();
        }

        @Override
        public Optional<BusinessProcessLink> findByBusiness(long tenantId, String businessType, long businessId) {
            return store.values().stream()
                    .filter(l -> l.tenantId() == tenantId
                            && l.businessType().equals(businessType)
                            && l.businessId() == businessId)
                    .findFirst();
        }
    }
}
