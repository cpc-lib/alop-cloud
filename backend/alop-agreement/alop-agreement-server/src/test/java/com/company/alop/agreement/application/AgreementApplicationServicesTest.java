package com.company.alop.agreement.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.api.dto.AgreementClosureReadinessDto;
import com.company.alop.agreement.api.dto.AgreementView;
import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.api.enums.PartyType;
import com.company.alop.agreement.application.assembler.AgreementAssembler;
import com.company.alop.agreement.application.command.HandoverCommands;
import com.company.alop.agreement.application.handler.HandoverCommandHandler;
import com.company.alop.agreement.application.query.AgreementQueries;
import com.company.alop.agreement.application.query.AgreementQueryHandler;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.handover.HandoverOrder;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.support.InMemoryAgreementRepositories;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AgreementApplicationServicesTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-01T00:00:00Z");

  private InMemoryAgreementRepositories repos;
  private AgreementQueryHandler queryHandler;
  private HandoverCommandHandler handoverHandler;
  private Agreement agreement;

  @BeforeEach
  void setUp() {
    repos = new InMemoryAgreementRepositories();
    queryHandler = new AgreementQueryHandler(
        repos.agreements, repos.parties, repos.transfers, repos.handovers);
    handoverHandler = new HandoverCommandHandler(repos.agreements, repos.handovers, repos.txPort());
    agreement = Agreement.createDraft(
        10L, 100L, "AGR-001", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("12000"), new BigDecimal("2000"), NOW);
    repos.agreements.create(agreement);
  }

  @Test
  void queryHandlerProjectsAgreementParties360AndExpiring() {
    repos.parties.create(AgreementParty.create(
        1L, 100L, 10L, PartyRole.LESSEE, PartyType.PERSON, 200L, null, null, "张三",
        null, null, null, "138****8000", "zh***@example.com", null, null, null, null,
        NOW, null, "CUSTOMER", 200L));
    repos.parties.create(AgreementParty.create(
        2L, 100L, 10L, PartyRole.LESSOR, PartyType.COMPANY, null, 88L, null, "业主公司",
        "91310000", null, null, null, null, null, null, null, null, NOW, null, "ORG", 88L));
    handoverHandler.create(new HandoverCommands.CreateHandoverCommand(
        100L, 50L, "HO-1", 10L, "MOVE_IN", START, NOW));

    AgreementView view = queryHandler.getAgreement(new AgreementQueries.GetAgreementQuery(100L, 10L));
    assertEquals("AGR-001", view.agreementNo());
    assertEquals(1, queryHandler.listCustomerAgreements(
        new AgreementQueries.ListCustomerAgreementsQuery(100L, 200L)).size());
    assertEquals(2, queryHandler.listParties(
        new AgreementQueries.ListAgreementPartiesQuery(100L, 10L, false)).size());
    assertEquals(1, queryHandler.activeLessees(100L, 10L, NOW).size());
    var view360 = queryHandler.agreement360(new AgreementQueries.Agreement360Query(100L, 10L));
    assertEquals(1, view360.handovers().size());
    assertEquals(1, queryHandler.listExpiringAgreements(new AgreementQueries.ListExpiringAgreementsQuery(
        100L, START, END.plusSeconds(1))).size());
    assertTrue(queryHandler.listExpiringAgreements(new AgreementQueries.ListExpiringAgreementsQuery(
        100L, END.plusSeconds(1), END.plusSeconds(2))).isEmpty());
    assertThrows(BusinessException.class,
        () -> queryHandler.getAgreement(new AgreementQueries.GetAgreementQuery(999L, 10L)));
  }

  @Test
  void handoverRequiresSignedFileAndItemsAndCompletes() {
    HandoverOrder order = handoverHandler.create(new HandoverCommands.CreateHandoverCommand(
        100L, 50L, "HO-1", 10L, "MOVE_IN", START, NOW));
    assertEquals(HandoverOrder.Status.PLANNED, order.status());
    assertThrows(BusinessException.class, () -> handoverHandler.complete(
        new HandoverCommands.CompleteHandoverCommand(100L, 50L, 77L, NOW)));

    handoverHandler.addItem(new HandoverCommands.AddHandoverItemCommand(
        100L, 60L, 50L, "METER_ELECTRIC", "电表读数", "100", "120",
        new BigDecimal("20.00"), 5L, NOW));
    HandoverOrder completed = handoverHandler.complete(
        new HandoverCommands.CompleteHandoverCommand(100L, 50L, 77L, NOW.plusSeconds(10)));
    assertEquals(HandoverOrder.Status.COMPLETED, completed.status());
    var dto = queryHandler.getHandover(new AgreementQueries.HandoverQuery(100L, 50L));
    assertEquals("COMPLETED", dto.status());
    assertEquals(1, dto.items().size());
    assertEquals("120", dto.items().get(0).afterValue());
  }

  @Test
  void assemblerMapsClosureReadinessBlockers() {
    AgreementClosureReadinessDto ready = AgreementAssembler.toReadiness(
        10L, AgreementClosureFacts.allCompleted());
    assertTrue(ready.closable());
    assertTrue(ready.blockers().isEmpty());

    AgreementClosureReadinessDto blocked = AgreementAssembler.toReadiness(
        10L, new AgreementClosureFacts(true, false, false, true, true, true, true, true));
    assertFalse(blocked.closable());
    assertEquals(List.of("OCCUPANCY", "RECEIVABLE"), blocked.blockers());
  }

  @Test
  void unknownAgreementFailsWithNotFoundCode() {
    BusinessException ex = assertThrows(BusinessException.class, () -> handoverHandler.create(
        new HandoverCommands.CreateHandoverCommand(100L, 51L, "HO-2", 999L, "MOVE_IN", START, NOW)));
    assertEquals(AgreementErrors.AGREEMENT_NOT_FOUND.code(), ex.error().code());
  }
}
