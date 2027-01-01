package cc.ivera.alop.crm.api.rpc;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Dubbo 3 Triple internal RPC contract exposed by {@code alop-crm} (:20807) for tenant-scoped
 * customer and Customer-360 read queries.
 */
public interface CrmInternalRpcService {

  CustomerReply findCustomer(long tenantId, long customerId);

  Customer360Reply getCustomer360(long tenantId, long customerId);

  record CustomerRecord(
      long id,
      long tenantId,
      String customerNo,
      String customerType,
      String customerName,
      String email,
      Long ownerUserId,
      Long ownerTeamId,
      String status,
      Long mergedToCustomerId,
      int version) implements Serializable {}

  record OpportunityRecord(
      long id,
      long tenantId,
      String opportunityNo,
      long customerId,
      String opportunityType,
      String stage,
      String lostReasonCode,
      String lostReason,
      Long ownerUserId,
      int version,
      String stageEnterAtIso) implements Serializable {}

  record ViewingRecord(
      long id,
      long tenantId,
      String viewingNo,
      long customerId,
      Long opportunityId,
      String appointmentTimeIso,
      long advisorId,
      String status,
      String intentionLevel,
      String customerFeedback,
      String completedAtIso) implements Serializable {}

  record QuotationRecord(
      long id,
      long tenantId,
      String quotationNo,
      long customerId,
      long opportunityId,
      int currentVersionNo,
      String status,
      int version) implements Serializable {}

  record CustomerReply(
      boolean found,
      CustomerRecord customer) implements Serializable {

    public static CustomerReply present(CustomerRecord customer) {
      return new CustomerReply(true, customer);
    }

    public static CustomerReply empty() {
      return new CustomerReply(false, null);
    }
  }

  record Customer360Reply(
      long tenantId,
      long customerId,
      CustomerRecord customer,
      List<OpportunityRecord> opportunities,
      List<ViewingRecord> viewings,
      List<QuotationRecord> quotations) implements Serializable {

    public Customer360Reply {
      opportunities = opportunities == null ? new ArrayList<>() : new ArrayList<>(opportunities);
      viewings = viewings == null ? new ArrayList<>() : new ArrayList<>(viewings);
      quotations = quotations == null ? new ArrayList<>() : new ArrayList<>(quotations);
    }
  }
}
