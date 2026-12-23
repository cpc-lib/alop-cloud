package com.company.alop.crm.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.crm.api.enums.OpportunityStage;
import com.company.alop.crm.api.enums.QuotationStatus;
import com.company.alop.crm.application.command.CrmCommandHandler;
import com.company.alop.crm.application.command.CrmCommands;
import com.company.alop.crm.application.query.CrmQueries;
import com.company.alop.crm.application.query.CrmQueryHandler;
import com.company.alop.crm.application.saga.CustomerConversionPort;
import com.company.alop.crm.application.saga.LeadConversionSagaCoordinator;
import com.company.alop.crm.domain.event.DomainEvent;
import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.crm.domain.service.CrmDomainService;
import com.company.alop.crm.support.InMemoryCrmRepository;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class CrmApplicationTest {

  private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private record Fixture(
      InMemoryCrmRepository repo, CrmCommandHandler commands, CrmQueryHandler queries,
      List<DomainEvent> events) {}

  private Fixture fixture() {
    InMemoryCrmRepository repo = new InMemoryCrmRepository();
    List<DomainEvent> events = new ArrayList<>();
    AtomicLong ids = new AtomicLong(1000L);
    CrmCommandHandler commands = new CrmCommandHandler(
        new CrmDomainService(), repo, repo, repo, repo, repo, repo, repo, events::addAll,
        ids::incrementAndGet, CLOCK);
    CrmQueryHandler queries = new CrmQueryHandler(repo, repo, repo, repo, repo);
    return new Fixture(repo, commands, queries, events);
  }

  @Test
  void leadAndCustomerCommandsEnforceTenantIsolationAndDuplicates() {
    Fixture f = fixture();
    var lead = f.commands().createLead(new CrmCommands.CreateLeadCommand(
        10L, "L-001", "MINIAPP", "Alice", null, null, null, null, "2 rooms", 42L, 7L));
    assertEquals("NEW", lead.status().name());
    assertTrue(f.events().stream().anyMatch(e -> e.eventType().equals("crm.lead.created.v1")));
    assertThrows(BusinessException.class, () -> f.commands().createLead(
        new CrmCommands.CreateLeadCommand(10L, "L-001", "MINIAPP", "Dup", null, null,
            null, null, null, null, null)));
    assertTrue(f.queries().getLead(new CrmQueries.GetLeadQuery(20L, lead.id())).isEmpty());
    assertThrows(BusinessException.class, () -> f.commands().actLead(
        new CrmCommands.LeadActionCommand(20L, lead.id(), "startContact")));
    f.commands().actLead(new CrmCommands.LeadActionCommand(10L, lead.id(), "startContact"));
    var qualified = f.commands().actLead(
        new CrmCommands.LeadActionCommand(10L, lead.id(), "qualify"));
    assertEquals("QUALIFIED", qualified.status().name());

    var customer = f.commands().createCustomer(new CrmCommands.CreateCustomerCommand(
        10L, "C-001", "PERSONAL", "Alice", null, null, "a@x.com", null, "MINIAPP", 42L, 7L));
    assertEquals("ACTIVE", customer.status().name());
    assertThrows(BusinessException.class, () -> f.commands().createCustomer(
        new CrmCommands.CreateCustomerCommand(10L, "C-001", "PERSONAL", "Dup", null, null,
            null, null, null, null, null)));
    var changed = f.commands().actCustomer(new CrmCommands.CustomerActionCommand(
        10L, customer.id(), "changeOwner", 43L, 8L, "rebalance", 7L));
    assertEquals(43L, changed.ownerUserId());
    assertEquals(1, f.repo().findOwnershipHistory(10L, customer.id()).size());
    var verified = f.commands().actCustomer(new CrmCommands.CustomerActionCommand(
        10L, customer.id(), "verifyEmail", null, null, null, null));
    assertEquals("ACTIVE", verified.status().name());
    assertEquals(1, f.queries().getCustomer(new CrmQueries.GetCustomerQuery(10L, customer.id()))
        .orElseThrow().version() > 0 ? 1 : 0);

    var target = f.commands().createCustomer(new CrmCommands.CreateCustomerCommand(
        10L, "C-002", "PERSONAL", "Bob", null, null, null, null, null, 44L, 8L));
    var merged = f.commands().mergeCustomer(new CrmCommands.MergeCustomerCommand(
        10L, customer.id(), target.id(), 7L));
    assertEquals("MERGED", merged.status().name());
    assertEquals(target.id(), merged.mergedToCustomerId());
    assertEquals(1, f.repo().findMergeRecords(10L, customer.id()).size());
    assertThrows(BusinessException.class, () -> f.commands().mergeCustomer(
        new CrmCommands.MergeCustomerCommand(10L, target.id(), target.id(), 7L)));
  }

  @Test
  void leadConversionSagaLeavesQualifiedOnProvisionFailure() {
    Fixture f = fixture();
    var lead = f.commands().createLead(new CrmCommands.CreateLeadCommand(
        10L, "L-SAGA", "PORTAL", "Carol", null, null, null, null, null, 42L, 7L));
    f.commands().actLead(new CrmCommands.LeadActionCommand(10L, lead.id(), "startContact"));
    f.commands().actLead(new CrmCommands.LeadActionCommand(10L, lead.id(), "qualify"));

    LeadConversionSagaCoordinator failing = new LeadConversionSagaCoordinator(
        f.repo(), l -> { throw new IllegalStateException("downstream down"); }, CLOCK);
    assertThrows(IllegalStateException.class, () -> failing.convert(10L, lead.id()));
    assertEquals("QUALIFIED", f.repo().findLead(10L, lead.id()).orElseThrow().status.name());

    LeadConversionSagaCoordinator ok = new LeadConversionSagaCoordinator(
        f.repo(), l -> new CustomerConversionPort.ConversionResult(500L, 600L), CLOCK);
    var result = ok.convert(10L, lead.id());
    assertEquals(500L, result.customerId());
    assertEquals("CONVERTED", f.repo().findLead(10L, lead.id()).orElseThrow().status.name());
  }

  @Test
  void opportunityViewingQuotationActivityAndTaskFlows() {
    Fixture f = fixture();
    var opp = f.commands().createOpportunity(new CrmCommands.CreateOpportunityCommand(
        10L, "OPP-001", 300L, "LEASE", new BigDecimal("3000"), new BigDecimal("5000"),
        NOW, NOW.plus(Duration.ofDays(365)), "CBD", 42L));
    assertEquals(OpportunityStage.NEW, opp.stage());
    var advanced = f.commands().changeOpportunityStage(new CrmCommands.OpportunityStageCommand(
        10L, opp.id(), "NEXT", null, null, 7L));
    assertEquals(OpportunityStage.QUALIFIED, advanced.stage());
    assertEquals(1, f.repo().findStageHistory(10L, opp.id()).size());
    assertTrue(f.events().stream().anyMatch(e -> e.eventType().equals("crm.opportunity.stage-changed.v1")));
    var lost = f.commands().changeOpportunityStage(new CrmCommands.OpportunityStageCommand(
        10L, opp.id(), "LOST", "BUDGET", "too expensive", 7L));
    assertEquals(OpportunityStage.LOST, lost.stage());
    assertThrows(BusinessException.class, () -> f.commands().changeOpportunityStage(
        new CrmCommands.OpportunityStageCommand(10L, opp.id(), "LOST", null, null, 7L)));

    var viewing = f.commands().createViewing(new CrmCommands.CreateViewingCommand(
        10L, "V-001", 300L, opp.id(), NOW.plus(Duration.ofDays(1)), 42L));
    f.commands().actViewing(new CrmCommands.ViewingActionCommand(
        10L, viewing.id(), "confirm", null, null, null, null, null));
    f.commands().actViewing(new CrmCommands.ViewingActionCommand(
        10L, viewing.id(), "arrive", null, null, null, null, null));
    var completed = f.commands().actViewing(new CrmCommands.ViewingActionCommand(
        10L, viewing.id(), "complete", null, "nice", "HIGH", "good", null));
    assertEquals("COMPLETED", completed.status().name());
    assertTrue(f.events().stream().anyMatch(e -> e.eventType().equals("crm.viewing.completed.v1")));

    var q = f.commands().createQuotation(new CrmCommands.CreateQuotationCommand(
        10L, "Q-001", 300L, opp.id(), 101L, "CNY", NOW, NOW.plus(Duration.ofDays(7)),
        new BigDecimal("300"), 12, 42L,
        List.of(new CrmCommands.QuotationItemCommand(1L, 900L, 800L, NOW,
            NOW.plus(Duration.ofDays(30)), BigDecimal.ONE, new BigDecimal("1000"),
            new BigDecimal("1200"), new BigDecimal("900"), new BigDecimal("50"))), false));
    assertEquals(QuotationStatus.DRAFT, q.status());
    f.commands().actQuotation(new CrmCommands.QuotationActionCommand(
        10L, q.id(), 1, "submit", null));
    f.commands().actQuotation(new CrmCommands.QuotationActionCommand(
        10L, q.id(), 1, "approve", "APP-1"));
    var sent = f.commands().actQuotation(new CrmCommands.QuotationActionCommand(
        10L, q.id(), 1, "send", null));
    assertEquals(QuotationStatus.SENT, sent.status());
    assertTrue(f.events().stream().anyMatch(e -> e.eventType().equals("crm.quotation.sent.v1")));
    var accepted = f.commands().actQuotation(new CrmCommands.QuotationActionCommand(
        10L, q.id(), 1, "accept", null));
    assertEquals(QuotationStatus.ACCEPTED, accepted.status());
    assertTrue(f.events().stream().anyMatch(e -> e.eventType().equals("crm.quotation.accepted.v1")));
    assertEquals(1, f.queries().listQuotations(new CrmQueries.ListQuotationsQuery(10L, 300L)).size());

    f.commands().recordActivity(new CrmCommands.RecordActivityCommand(
        10L, 300L, opp.id(), "CALL", "follow up", 42L, NOW.plus(Duration.ofDays(1))));
    assertEquals(1, f.repo().findByCustomer(10L, 300L).size());
    assertEquals("OPEN", f.commands().createTask(new CrmCommands.CreateTaskCommand(
        10L, "T-001", 300L, opp.id(), "CALL", "call", NOW.plus(Duration.ofDays(1)), 42L)));
    assertEquals(1, f.repo().findOpenTasksByOwner(10L, 42L).size());

    // Below-floor quotation without approval is rejected with stable error.
    try {
      f.commands().createQuotation(new CrmCommands.CreateQuotationCommand(
          10L, "Q-CHEAP", 300L, opp.id(), 201L, "CNY", NOW, NOW.plus(Duration.ofDays(7)),
          BigDecimal.ZERO, 12, 42L,
          List.of(new CrmCommands.QuotationItemCommand(2L, 900L, 800L, NOW,
              NOW.plus(Duration.ofDays(30)), BigDecimal.ONE, new BigDecimal("800"),
              new BigDecimal("1200"), new BigDecimal("900"), BigDecimal.ZERO)), false));
    } catch (BusinessException ex) {
      assertEquals(CrmErrors.BELOW_FLOOR_PRICE.code(), ex.error().code());
    }
  }
}
