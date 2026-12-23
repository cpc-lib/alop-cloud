package com.company.alop.crm.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.crm.api.enums.CustomerStatus;
import com.company.alop.crm.api.enums.LeadStatus;
import com.company.alop.crm.api.enums.OpportunityStage;
import com.company.alop.crm.api.enums.QuotationStatus;
import com.company.alop.crm.api.enums.ViewingStatus;
import com.company.alop.crm.domain.activity.CrmActivity;
import com.company.alop.crm.domain.assignment.LeadAssignmentPolicy;
import com.company.alop.crm.domain.customer.Customer;
import com.company.alop.crm.domain.customer.CustomerContact;
import com.company.alop.crm.domain.lead.Lead;
import com.company.alop.crm.domain.lead.LeadStateMachine;
import com.company.alop.crm.domain.lostreason.LostReason;
import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.crm.domain.opportunity.Opportunity;
import com.company.alop.crm.domain.opportunity.OpportunityStateMachine;
import com.company.alop.crm.domain.policy.CustomerBlacklistPolicy;
import com.company.alop.crm.domain.policy.QuotationPricingPolicy;
import com.company.alop.crm.domain.quotation.Quotation;
import com.company.alop.crm.domain.quotation.QuotationItem;
import com.company.alop.crm.domain.quotation.QuotationVersion;
import com.company.alop.crm.domain.service.CrmDomainService;
import com.company.alop.crm.domain.specification.BlacklistOverrideSpecification;
import com.company.alop.crm.domain.specification.QuotationBelowFloorSpecification;
import com.company.alop.crm.domain.task.CrmTask;
import com.company.alop.crm.domain.viewing.Viewing;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class CrmDomainTest {

  private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");
  private final CrmDomainService domain = new CrmDomainService();

  @Test
  void leadStateMachineAssignmentAndFirstContactSla() {
    Lead lead = Lead.create(1L, 10L, "L-001", "MINIAPP", "Alice", null, null, null, null,
        "2 bedrooms", null, null, NOW);
    assertEquals(LeadStatus.NEW, lead.status);
    assertTrue(LeadAssignmentPolicy.firstContactOverdue(lead, NOW.plus(Duration.ofHours(25))));
    LeadAssignmentPolicy.assign(lead, 42L, 7L, NOW);
    assertEquals(42L, lead.ownerUserId);
    lead.startContact(NOW);
    assertEquals(LeadStatus.CONTACTING, lead.status);
    assertNotNull(lead.firstContactAt);
    lead.qualify(NOW);
    lead.convert(NOW);
    assertEquals(LeadStatus.CONVERTED, lead.status);
    assertThrows(BusinessException.class, () -> lead.invalidate(NOW));
    assertFalse(LeadStateMachine.canTransition(LeadStatus.CONVERTED, LeadStatus.NEW));

    Lead invalid = Lead.create(2L, 10L, "L-002", "PORTAL", "Bob", null, null, null, null,
        null, null, null, NOW);
    invalid.invalidate(NOW);
    assertEquals(LeadStatus.INVALID, invalid.status);
  }

  @Test
  void customerBlacklistMergeVerificationAndOwnership() {
    Customer c = Customer.create(1L, 10L, "C-001", "PERSONAL", "Alice", null, null,
        "a@x.com", null, "MINIAPP", 42L, 7L, NOW);
    assertEquals(CustomerStatus.ACTIVE, c.status);
    assertTrue(new BlacklistOverrideSpecification(false).isSatisfiedBy(c));
    c.blacklist(NOW);
    assertThrows(BusinessException.class, () -> CustomerBlacklistPolicy.assertNotBlacklisted(c, false));
    CustomerBlacklistPolicy.assertNotBlacklisted(c, true);
    assertFalse(new BlacklistOverrideSpecification(false).isSatisfiedBy(c));
    assertTrue(new BlacklistOverrideSpecification(true).isSatisfiedBy(c));
    c.unblacklist(NOW);
    Long old = c.changeOwner(43L, 8L, NOW);
    assertEquals(42L, old);
    c.verifyPhone(NOW);
    c.verifyEmail(NOW);
    assertNotNull(c.phoneVerifiedAt);
    c.mergeInto(2L, NOW);
    assertEquals(CustomerStatus.MERGED, c.status);
    assertEquals(2L, c.mergedToCustomerId);
    assertThrows(BusinessException.class, () -> c.mergeInto(1L, NOW));

    CustomerContact contact = CustomerContact.create(1L, 10L, 1L, "Alice", null, null,
        "a@x.com", "Owner", true, NOW);
    contact.markBillingContact();
    contact.verifyEmail(NOW);
    assertTrue(contact.canReceiveTransactionalNotification());
    contact.disableReceiveTransactionalNotification();
    assertFalse(contact.canReceiveTransactionalNotification());
  }

  @Test
  void opportunityPipelineLostReopenAndHistory() {
    Opportunity o = Opportunity.create(1L, 10L, "OPP-001", 300L, "LEASE",
        new BigDecimal("3000"), new BigDecimal("5000"), NOW, NOW.plus(Duration.ofDays(365)),
        "CBD", 42L, NOW);
    assertEquals(OpportunityStage.NEW, o.stage);
    assertEquals(OpportunityStage.NEW, o.moveToNext(NOW));
    assertEquals(OpportunityStage.QUALIFIED, o.stage);
    assertThrows(BusinessException.class, () -> o.moveTo(OpportunityStage.WON, null, null, NOW));
    assertEquals(OpportunityStage.QUALIFIED,
        o.moveTo(OpportunityStage.LOST, "BUDGET", "too expensive", NOW));
    assertEquals(OpportunityStage.LOST, o.stage);
    assertEquals("BUDGET", o.lostReasonCode);
    assertEquals(OpportunityStage.LOST, o.reopen(NOW));
    assertEquals(OpportunityStage.QUALIFIED, o.stage);
    assertTrue(OpportunityStateMachine.canTransition(OpportunityStage.LOST, OpportunityStage.QUALIFIED));
    assertEquals("BUDGET", LostReason.of("BUDGET", "x").code());
    assertThrows(BusinessException.class, () -> LostReason.of(" ", "x"));
  }

  @Test
  void viewingLifecycle() {
    Viewing v = Viewing.create(1L, 10L, "V-001", 300L, 1L, NOW.plus(Duration.ofDays(1)), 42L);
    assertEquals(ViewingStatus.PENDING, v.status);
    v.confirm();
    v.arrive(NOW);
    assertEquals(ViewingStatus.ARRIVED, v.status);
    assertThrows(BusinessException.class, () -> v.cancel());
    v.complete("nice", "HIGH", "good", NOW.plus(Duration.ofDays(1)), NOW);
    assertEquals(ViewingStatus.COMPLETED, v.status);
    assertEquals("HIGH", v.intentionLevel);
    Viewing cancelled = Viewing.create(2L, 10L, "V-002", 300L, null,
        NOW.plus(Duration.ofDays(1)), 42L);
    cancelled.cancel();
    assertEquals(ViewingStatus.CANCELLED, cancelled.status);
    Viewing noShow = Viewing.create(3L, 10L, "V-003", 300L, null,
        NOW.plus(Duration.ofDays(1)), 42L);
    noShow.confirm();
    noShow.markNoShow();
    assertEquals(ViewingStatus.NO_SHOW, noShow.status);
  }

  @Test
  void quotationVersioningPricingFloorImmutabilityAndExpiry() {
    QuotationItem item = QuotationItem.create(1L, 10L, 101L, 900L, 800L,
        NOW, NOW.plus(Duration.ofDays(30)), BigDecimal.ONE, new BigDecimal("1000.00"),
        new BigDecimal("1200.00"), new BigDecimal("900.00"), new BigDecimal("50.00"));
    assertEquals(new BigDecimal("950.00"), item.finalAmount);
    assertFalse(new QuotationBelowFloorSpecification().isSatisfiedBy(item));

    Quotation q = domain.createQuotation(1L, 10L, "Q-001", 300L, 1L, 101L, "CNY",
        NOW, NOW.plus(Duration.ofDays(7)), new BigDecimal("300.00"), 12, 42L,
        List.of(item), false, NOW);
    assertEquals(QuotationStatus.DRAFT, q.status);
    assertThrows(BusinessException.class, () -> q.send(1, NOW));
    q.submitForApproval(1);
    q.approve(1, "APPROVAL-1");
    assertEquals(QuotationStatus.APPROVED, q.status);
    q.send(1, NOW);
    assertEquals(QuotationStatus.SENT, q.status);
    assertEquals(QuotationStatus.SENT, q.currentVersion().status);
    q.accept(1, NOW.plus(Duration.ofDays(1)));
    assertEquals(QuotationStatus.ACCEPTED, q.status);
    assertThrows(BusinessException.class, () -> q.addVersion(
        QuotationVersion.create(103L, 10L, 1L, 2, "CNY", NOW, NOW.plus(Duration.ofDays(7)),
            BigDecimal.ZERO, 12, 42L, List.of(item), NOW)));

    QuotationItem cheap = QuotationItem.create(2L, 10L, 201L, 900L, 800L,
        NOW, NOW.plus(Duration.ofDays(30)), BigDecimal.ONE, new BigDecimal("800.00"),
        new BigDecimal("1200.00"), new BigDecimal("900.00"), BigDecimal.ZERO);
    assertTrue(new QuotationBelowFloorSpecification().isSatisfiedBy(cheap));
    assertThrows(BusinessException.class, () -> QuotationPricingPolicy.validate(List.of(cheap), false));
    QuotationPricingPolicy.validate(List.of(cheap), true);

    Quotation q2 = domain.createQuotation(2L, 10L, "Q-002", 300L, 1L, 301L, "CNY",
        NOW, NOW.plus(Duration.ofDays(1)), BigDecimal.ZERO, 12, 42L,
        List.of(item), false, NOW);
    q2.submitForApproval(1);
    q2.approve(1, "A2");
    q2.send(1, NOW);
    assertTrue(q2.expireIfDue(NOW.plus(Duration.ofDays(2))));
    assertEquals(QuotationStatus.EXPIRED, q2.status);
    QuotationVersion v2 = domain.addQuotationVersion(q2, 302L, "CNY", NOW,
        NOW.plus(Duration.ofDays(10)), BigDecimal.ZERO, 12, 42L, List.of(item), false,
        NOW.plus(Duration.ofDays(2)));
    assertEquals(2, v2.versionNo);
    assertEquals(2, q2.currentVersionNo);
    assertThrows(BusinessException.class, () -> q2.submitForApproval(1));
  }

  @Test
  void activityTaskAndErrors() {
    CrmActivity activity = CrmActivity.record(1L, 10L, 300L, 1L, "CALL", "follow up",
        42L, NOW.plus(Duration.ofDays(1)), NOW);
    assertEquals("CALL", activity.activityType);
    CrmTask task = CrmTask.create(1L, 10L, "T-001", 300L, 1L, "CALL", "call customer",
        NOW.plus(Duration.ofDays(1)), 42L);
    assertEquals("OPEN", task.status);
    task.complete();
    assertEquals("DONE", task.status);
    assertThrows(BusinessException.class, task::complete);
    assertEquals("CRM_QUOTATION_BELOW_FLOOR", CrmErrors.BELOW_FLOOR_PRICE.code());
  }
}
