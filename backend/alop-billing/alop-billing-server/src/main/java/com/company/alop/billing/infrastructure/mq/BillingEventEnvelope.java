package com.company.alop.billing.infrastructure.mq;

import com.company.alop.billing.domain.event.BillCancelledDomainEvent;
import com.company.alop.billing.domain.event.BillIssuedDomainEvent;
import com.company.alop.billing.domain.event.BillingDomainEvent;
import com.company.alop.billing.domain.event.PropertyManagementFeeBilledDomainEvent;
import com.company.alop.billing.domain.event.UtilityUsageCalculatedDomainEvent;
import com.company.alop.billing.domain.event.UtilityUsageCorrectedDomainEvent;
import java.util.Objects;

/**
 * Builds canonical V7.0 JSON event envelopes for {@code alop-billing} outbox publication.
 */
public final class BillingEventEnvelope {

  public static final String SCHEMA_VERSION = "1.0";

  private BillingEventEnvelope() {}

  public static String toJson(BillingDomainEvent event, String traceId) {
    Objects.requireNonNull(event, "event must not be null");
    String tid = (traceId == null || traceId.isBlank()) ? event.eventId() : traceId.trim();
    String dataJson = serializeData(event);
    return "{\"eventId\":\"" + escape(event.eventId())
        + "\",\"eventType\":\"" + escape(event.eventType().wireName())
        + "\",\"eventVersion\":\"" + SCHEMA_VERSION
        + "\",\"aggregateType\":\"" + escape(event.eventType().aggregateType())
        + "\",\"aggregateId\":\"" + event.aggregateId()
        + "\",\"aggregateVersion\":" + event.aggregateVersion()
        + ",\"tenantId\":\"" + event.tenantId()
        + "\",\"traceId\":\"" + escape(tid)
        + "\",\"occurredAt\":\"" + event.occurredAt()
        + "\",\"data\":" + dataJson + "}";
  }

  private static String serializeData(BillingDomainEvent event) {
    if (event instanceof BillIssuedDomainEvent e) {
      return "{\"billId\":" + e.billId()
          + ",\"billNo\":\"" + escape(e.billNo())
          + "\",\"agreementId\":" + e.agreementId()
          + ",\"customerId\":" + e.customerId()
          + ",\"chargeType\":\"" + escape(e.chargeType())
          + "\",\"dueDate\":\"" + e.dueDate()
          + "\",\"payableAmount\":\"" + e.payableAmount().toPlainString()
          + "\",\"currency\":\"" + escape(e.currency()) + "\"}";
    }
    if (event instanceof BillCancelledDomainEvent e) {
      return "{\"billId\":" + e.billId()
          + ",\"billNo\":\"" + escape(e.billNo())
          + "\",\"reason\":\"" + escape(e.reason()) + "\"}";
    }
    if (event instanceof UtilityUsageCalculatedDomainEvent e) {
      return "{\"usagePeriodId\":" + e.usagePeriodId()
          + ",\"meterId\":" + e.meterId()
          + ",\"utilityType\":\"" + escape(e.utilityType())
          + "\",\"billableUsage\":\"" + e.billableUsage().toPlainString()
          + "\",\"tariffPlanId\":" + e.tariffPlanId()
          + ",\"tariffVersion\":" + e.tariffVersion() + "}";
    }
    if (event instanceof UtilityUsageCorrectedDomainEvent e) {
      return "{\"billId\":" + e.billId()
          + ",\"originalUsagePeriodId\":" + e.originalUsagePeriodId()
          + ",\"correctedUsagePeriodId\":" + e.correctedUsagePeriodId()
          + ",\"deltaUsage\":\"" + e.deltaUsage().toPlainString()
          + "\",\"reason\":\"" + escape(e.reason()) + "\"}";
    }
    if (event instanceof PropertyManagementFeeBilledDomainEvent e) {
      return "{\"billId\":" + e.billId()
          + ",\"billNo\":\"" + escape(e.billNo())
          + "\",\"chargeableAreaSnapshot\":\"" + e.chargeableAreaSnapshot().toPlainString()
          + "\",\"rateVersion\":" + e.rateVersion()
          + ",\"amount\":\"" + e.amount().toPlainString()
          + "\",\"currency\":\"" + escape(e.currency()) + "\"}";
    }
    throw new IllegalArgumentException("Unsupported BillingDomainEvent: " + event.getClass().getName());
  }

  private static String escape(String value) {
    if (value == null) return "";
    return value.replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\r", "\\r");
  }
}
