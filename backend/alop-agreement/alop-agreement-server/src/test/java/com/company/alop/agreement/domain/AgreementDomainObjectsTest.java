package com.company.alop.agreement.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.api.enums.AgreementChangeType;
import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.api.enums.PartyType;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.change.AgreementChange;
import com.company.alop.agreement.domain.handover.HandoverItem;
import com.company.alop.agreement.domain.handover.HandoverOrder;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.domain.policy.AgreementPartyPolicy;
import com.company.alop.agreement.domain.policy.SensitiveDataMasker;
import com.company.alop.agreement.domain.renewal.RenewalPriority;
import com.company.alop.agreement.domain.signature.SignatureProcess;
import com.company.alop.agreement.domain.snapshot.AgreementSnapshot;
import com.company.alop.agreement.domain.snapshot.AgreementSnapshotBuilder;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class AgreementDomainObjectsTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-01T00:00:00Z");

  private static Agreement draft() {
    return Agreement.createDraft(
        1L, 100L, "AGR-001", AgreementType.LEASE, 200L, 300L, 400L, null, START, END, "CNY",
        new BigDecimal("12000"), new BigDecimal("2000"), NOW);
  }

  private static AgreementParty party(long id, PartyRole role) {
    return AgreementParty.create(
        id, 100L, 1L, role, PartyType.PERSON, 200L, null, null, "张三",
        null, SensitiveDataMasker.maskIdNumber("110101199001011234"), "张三",
        SensitiveDataMasker.maskPhone("13800138000"),
        SensitiveDataMasker.maskEmail("zhangsan@example.com"), "地址", "银行",
        SensitiveDataMasker.maskBankAccount("6222021234567890"), null, NOW, null, "CUSTOMER", 200L);
  }

  @Test
  void sensitiveDataMaskingKeepsOnlySafeFragments() {
    assertEquals("138****8000", SensitiveDataMasker.maskPhone("13800138000"));
    assertEquals("zh***@example.com", SensitiveDataMasker.maskEmail("zhangsan@example.com"));
    assertEquals("****7890", SensitiveDataMasker.maskBankAccount("6222021234567890"));
    assertTrue(SensitiveDataMasker.maskIdNumber("110101199001011234").endsWith("1234"));
    assertTrue(SensitiveDataMasker.maskIdNumber("110101199001011234").contains("****"));
  }

  @Test
  void leasePartyPolicyRequiresExactlyOneActiveLesseeAndRejectsCrossTenant() {
    Agreement agreement = draft();
    AgreementPartyPolicy policy = new AgreementPartyPolicy();
    AgreementParty lessee = party(10L, PartyRole.LESSEE);
    policy.validate(agreement, List.of(lessee), NOW);

    BusinessException missing = assertThrows(BusinessException.class,
        () -> policy.validate(agreement, List.of(party(11L, PartyRole.LESSOR)), NOW));
    assertEquals(AgreementErrors.AGREEMENT_PARTY_INVALID.code(), missing.error().code());

    AgreementParty second = party(12L, PartyRole.LESSEE);
    assertThrows(BusinessException.class, () -> policy.validate(agreement, List.of(lessee, second), NOW));

    AgreementParty crossTenant = AgreementParty.create(
        13L, 999L, 1L, PartyRole.LESSOR, PartyType.COMPANY, null, 1L, null, "其他租户",
        null, null, null, null, null, null, null, null, null, NOW, null, "ORG", 1L);
    assertThrows(BusinessException.class, () -> policy.validate(agreement, List.of(lessee, crossTenant), NOW));
  }

  @Test
  void signedAgreementRejectsDirectPartyMutation() {
    Agreement agreement = draft();
    agreement.submit(NOW);
    agreement.approve(NOW);
    agreement.startSignature(NOW);
    agreement.sign(NOW, NOW);
    AgreementPartyPolicy policy = new AgreementPartyPolicy();
    BusinessException ex = assertThrows(BusinessException.class,
        () -> policy.ensureMutableBeforeSigning(agreement));
    assertEquals(AgreementErrors.AGREEMENT_PARTY_INVALID.code(), ex.error().code());
  }

  @Test
  void partyRemovalIsSoftAndKeepsHistory() {
    AgreementParty lessee = party(10L, PartyRole.LESSEE);
    lessee.remove(NOW.plusSeconds(10));
    assertEquals(AgreementParty.STATUS_REMOVED, lessee.status());
    assertEquals(NOW.plusSeconds(10), lessee.effectiveTo());
    assertEquals(1, lessee.version());
    assertThrows(IllegalStateException.class, () -> lessee.remove(NOW.plusSeconds(20)));
  }

  @Test
  void signedSnapshotCarriesAllV63FieldsAndIsImmutable() {
    String payload = new AgreementSnapshotBuilder()
        .chargeableArea(new BigDecimal("88.50"))
        .propertyFee("3.20", "MONTH")
        .addUtilityMeterBinding("electric:M-1")
        .addUtilityTariffPolicy("TARIFF-1")
        .parkingProfile("{\"plate\":\"A12345\"}")
        .addMeterReadingReference("MOVE_IN:READ-1")
        .buildJson();
    assertTrue(payload.contains("chargeableAreaSnapshot"));
    assertTrue(payload.contains("propertyFeeRate"));
    assertTrue(payload.contains("utilityMeterBindings"));
    assertTrue(payload.contains("utilityTariffPolicyIds"));
    assertTrue(payload.contains("parkingProfileSnapshot"));
    assertTrue(payload.contains("meterReadingReferences"));

    AgreementSnapshot snapshot = AgreementSnapshot.create(
        1L, 100L, 1L, 1, "SIGNED", payload, NOW);
    BusinessException ex = assertThrows(BusinessException.class, snapshot::assertMutableForChange);
    assertEquals(AgreementErrors.AGREEMENT_SNAPSHOT_IMMUTABLE.code(), ex.error().code());
    AgreementSnapshot moveIn = AgreementSnapshot.create(2L, 100L, 1L, 2, "MOVE_IN", "{}", NOW);
    moveIn.assertMutableForChange();
  }

  @Test
  void signatureProcessRequiresInProgressAndSha256() {
    SignatureProcess process = SignatureProcess.create(1L, 100L, 1L, "e-sign", "ELECTRONIC", NOW);
    assertThrows(BusinessException.class,
        () -> process.markSigned(10L, "a".repeat(64), NOW));
    process.start("PROC-1", NOW);
    assertThrows(IllegalArgumentException.class, () -> process.markSigned(10L, "bad", NOW));
    process.markSigned(10L, "A".repeat(64), NOW.plusSeconds(1));
    assertEquals(SignatureProcess.Status.SIGNED, process.status());
    assertEquals("a".repeat(64), process.fileSha256());
    assertThrows(BusinessException.class, () -> process.markSigned(11L, "b".repeat(64), NOW));
  }

  @Test
  void handoverRequiresItemsAndSignedFileToComplete() {
    HandoverOrder order = HandoverOrder.create(1L, 100L, "HO-1", 1L, "MOVE_IN", NOW);
    order.start(NOW);
    assertThrows(BusinessException.class, () -> order.complete(10L, NOW));
    order.addItem(new HandoverItem(
        1L, 100L, 1L, "METER_ELECTRIC", "电表读数", "100", "120",
        new BigDecimal("20.00"), 5L));
    order.complete(10L, NOW.plusSeconds(5));
    assertEquals(HandoverOrder.Status.COMPLETED, order.status());
    assertEquals(10L, order.signedFileId());
    assertThrows(BusinessException.class, () -> order.cancel());
  }

  @Test
  void renewalPriorityDecisionAndExpiry() {
    RenewalPriority priority = RenewalPriority.create(
        1L, 100L, 1L, 200L, 300L, NOW, END, "vip");
    assertTrue(priority.activeAt(NOW));
    assertThrows(BusinessException.class, () -> priority.expire(NOW));
    priority.decide(true, 9L, "ok", NOW.plusSeconds(1));
    assertEquals(RenewalPriority.Status.DECIDED, priority.status());
    assertTrue(priority.decisionReason().startsWith("APPROVED"));
    assertThrows(BusinessException.class, () -> priority.cancel());

    RenewalPriority expiring = RenewalPriority.create(
        2L, 100L, 1L, 200L, 300L, NOW, NOW.plusSeconds(10), "STANDARD");
    expiring.expire(NOW.plusSeconds(10));
    assertEquals(RenewalPriority.Status.EXPIRED, expiring.status());
  }

  @Test
  void agreementChangeAppendsLifecycle() {
    AgreementChange change = AgreementChange.createDraft(
        1L, 100L, 1L, "CHG-1", AgreementChangeType.PARTY_CHANGE, NOW, "change party",
        "{\"before\":true}", "{\"after\":true}", "wf-1", NOW);
    change.submit();
    change.requestApproval();
    change.approve();
    change.markEffective();
    assertEquals(AgreementChange.Status.EFFECTIVE, change.status());
    assertThrows(BusinessException.class, change::cancel);
    assertNotNull(change.afterSnapshot());
  }
}
