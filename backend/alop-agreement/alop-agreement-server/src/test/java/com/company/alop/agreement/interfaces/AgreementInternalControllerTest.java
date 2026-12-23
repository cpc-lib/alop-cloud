package com.company.alop.agreement.interfaces;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.api.dto.AgreementClosureReadinessDto;
import com.company.alop.agreement.api.dto.AgreementPartyDto;
import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.api.enums.PartyType;
import com.company.alop.agreement.application.query.AgreementQueryHandler;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.interfaces.internal.AgreementInternalController;
import com.company.alop.agreement.support.InMemoryAgreementRepositories;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class AgreementInternalControllerTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-01T00:00:00Z");

  private InMemoryAgreementRepositories repos;
  private AgreementInternalController controller;

  @BeforeEach
  void setUp() {
    repos = new InMemoryAgreementRepositories();
    controller = new AgreementInternalController(new AgreementQueryHandler(
        repos.agreements, repos.parties, repos.transfers, repos.handovers));
  }

  @Test
  void returnsAgreementAndActivePartiesForTrustedTenantHeader() {
    repos.agreements.create(Agreement.createDraft(
        10L, 100L, "AGR-001", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("1000"), BigDecimal.ZERO, NOW));
    repos.parties.create(AgreementParty.create(
        1L, 100L, 10L, PartyRole.LESSEE, PartyType.PERSON, 200L, null, null, "张三",
        null, null, null, "138****8000", null, null, null, null, null, NOW, null, "CUSTOMER", 200L));

    ResponseEntity<Map<String, Object>> agreement = controller.getAgreement(100L, 10L, "trace-1");
    assertEquals(200, agreement.getStatusCode().value());
    assertEquals("0", agreement.getBody().get("code"));
    assertEquals("trace-1", agreement.getBody().get("traceId"));
    assertTrue(agreement.getBody().get("data") instanceof com.company.alop.agreement.api.dto.AgreementView);

    ResponseEntity<Map<String, Object>> parties = controller.listParties(100L, 10L, null);
    Object data = parties.getBody().get("data");
    @SuppressWarnings("unchecked")
    List<AgreementPartyDto> items = data instanceof Map<?, ?> m
        ? (List<AgreementPartyDto>) m.get("items") : List.of();
    assertEquals(1, items.size());
    assertEquals(PartyRole.LESSEE, items.get(0).partyRole());
  }

  @Test
  void closureReadinessCombinesFactsAndAgreementStatus() {
    Agreement draft = Agreement.createDraft(
        10L, 100L, "AGR-001", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("1000"), BigDecimal.ZERO, NOW);
    repos.agreements.create(draft);
    var allDone = new AgreementInternalController.ClosureFactsRequest(
        true, true, true, true, true, true, true, true);
    ResponseEntity<Map<String, Object>> blocked =
        controller.closureReadiness(100L, 10L, allDone, "t");
    AgreementClosureReadinessDto blockedDto =
        (AgreementClosureReadinessDto) blocked.getBody().get("data");
    assertEquals(false, blockedDto.closable());
    assertTrue(blockedDto.blockers().contains("AGREEMENT_STATUS:DRAFT"));

    Agreement expired = Agreement.rehydrate(
        11L, 100L, "AGR-002", AgreementType.LEASE, 200L, 1L, 2L, null, NOW, START, END, "CNY",
        new BigDecimal("1000"), BigDecimal.ZERO, AgreementStatus.EXPIRED, "D1", null, 7, NOW, NOW);
    repos.agreements.create(expired);
    ResponseEntity<Map<String, Object>> ready =
        controller.closureReadiness(100L, 11L, allDone, "t");
    AgreementClosureReadinessDto readyDto = (AgreementClosureReadinessDto) ready.getBody().get("data");
    assertTrue(readyDto.closable());
    assertTrue(readyDto.blockers().isEmpty());

    var partial = new AgreementInternalController.ClosureFactsRequest(
        true, false, true, true, true, true, true, true);
    AgreementClosureReadinessDto partialDto = (AgreementClosureReadinessDto)
        controller.closureReadiness(100L, 11L, partial, "t").getBody().get("data");
    assertEquals(List.of("OCCUPANCY"), partialDto.blockers());
  }

  @Test
  void missingAgreementReturns404BusinessError() {
    ResponseEntity<Map<String, Object>> missing = controller.getAgreement(100L, 999L, "t");
    assertEquals(404, missing.getStatusCode().value());
    assertEquals("AGREEMENT_NOT_FOUND", missing.getBody().get("code"));
    ResponseEntity<Map<String, Object>> bad = controller.getAgreement(0L, 999L, "t");
    assertEquals(404, bad.getStatusCode().value());
  }
}
