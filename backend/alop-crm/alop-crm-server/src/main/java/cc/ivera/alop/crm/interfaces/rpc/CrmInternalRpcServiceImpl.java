package cc.ivera.alop.crm.interfaces.rpc;

import cc.ivera.alop.crm.api.client.CrmClient;
import cc.ivera.alop.crm.api.dto.Customer360Dto;
import cc.ivera.alop.crm.api.dto.CustomerDto;
import cc.ivera.alop.crm.api.dto.OpportunityDto;
import cc.ivera.alop.crm.api.dto.QuotationDto;
import cc.ivera.alop.crm.api.dto.ViewingDto;
import cc.ivera.alop.crm.api.rpc.CrmInternalRpcService;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService(version = "1.0.0", group = "alop")
public class CrmInternalRpcServiceImpl implements CrmInternalRpcService {

  private final CrmClient crmClient;

  public CrmInternalRpcServiceImpl(CrmClient crmClient) {
    this.crmClient = Objects.requireNonNull(crmClient, "crmClient must not be null");
  }

  @Override
  public CustomerReply findCustomer(long tenantId, long customerId) {
    Optional<CustomerDto> found = crmClient.findCustomer(tenantId, customerId);
    return found.map(dto -> CustomerReply.present(toCustomerRecord(dto)))
        .orElseGet(CustomerReply::empty);
  }

  @Override
  public Customer360Reply getCustomer360(long tenantId, long customerId) {
    Customer360Dto c360 = crmClient.getCustomer360(tenantId, customerId);
    if (c360 == null) {
      return new Customer360Reply(tenantId, customerId, null, new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    }
    List<OpportunityRecord> opps = new ArrayList<>();
    if (c360.opportunities() != null) {
      for (OpportunityDto o : c360.opportunities()) {
        opps.add(new OpportunityRecord(
            o.id(),
            o.tenantId(),
            o.opportunityNo(),
            o.customerId(),
            o.opportunityType(),
            o.stage() == null ? "NEW" : o.stage().name(),
            o.lostReasonCode(),
            o.lostReason(),
            o.ownerUserId(),
            o.version(),
            o.stageEnterAt() == null ? null : o.stageEnterAt().toString()));
      }
    }
    List<ViewingRecord> viewings = new ArrayList<>();
    if (c360.viewings() != null) {
      for (ViewingDto v : c360.viewings()) {
        viewings.add(new ViewingRecord(
            v.id(),
            v.tenantId(),
            v.viewingNo(),
            v.customerId(),
            v.opportunityId(),
            v.appointmentTime() == null ? null : v.appointmentTime().toString(),
            v.advisorId(),
            v.status() == null ? "PENDING" : v.status().name(),
            v.intentionLevel(),
            v.customerFeedback(),
            v.completedAt() == null ? null : v.completedAt().toString()));
      }
    }
    List<QuotationRecord> quotations = new ArrayList<>();
    if (c360.quotations() != null) {
      for (QuotationDto q : c360.quotations()) {
        quotations.add(new QuotationRecord(
            q.id(),
            q.tenantId(),
            q.quotationNo(),
            q.customerId(),
            q.opportunityId(),
            q.currentVersionNo(),
            q.status() == null ? "DRAFT" : q.status().name(),
            q.version()));
      }
    }
    return new Customer360Reply(
        c360.tenantId(),
        c360.customerId(),
        c360.customer() == null ? null : toCustomerRecord(c360.customer()),
        opps,
        viewings,
        quotations);
  }

  private static CustomerRecord toCustomerRecord(CustomerDto dto) {
    return new CustomerRecord(
        dto.id(),
        dto.tenantId(),
        dto.customerNo(),
        dto.customerType(),
        dto.customerName(),
        dto.email(),
        dto.ownerUserId(),
        dto.ownerTeamId(),
        dto.status() == null ? "ACTIVE" : dto.status().name(),
        dto.mergedToCustomerId(),
        dto.version());
  }
}
