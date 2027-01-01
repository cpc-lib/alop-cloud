package cc.ivera.alop.crm.infrastructure.client;

import cc.ivera.alop.crm.api.client.CrmClient;
import cc.ivera.alop.crm.api.dto.Customer360Dto;
import cc.ivera.alop.crm.api.dto.CustomerDto;
import cc.ivera.alop.crm.api.dto.OpportunityDto;
import cc.ivera.alop.crm.api.dto.QuotationDto;
import cc.ivera.alop.crm.api.dto.ViewingDto;
import cc.ivera.alop.crm.api.enums.CustomerStatus;
import cc.ivera.alop.crm.api.enums.OpportunityStage;
import cc.ivera.alop.crm.api.enums.QuotationStatus;
import cc.ivera.alop.crm.api.enums.ViewingStatus;
import cc.ivera.alop.crm.api.rpc.CrmInternalRpcService;
import cc.ivera.alop.crm.api.rpc.CrmInternalRpcService.Customer360Reply;
import cc.ivera.alop.crm.api.rpc.CrmInternalRpcService.CustomerRecord;
import cc.ivera.alop.crm.api.rpc.CrmInternalRpcService.CustomerReply;
import cc.ivera.alop.crm.api.rpc.CrmInternalRpcService.OpportunityRecord;
import cc.ivera.alop.crm.api.rpc.CrmInternalRpcService.QuotationRecord;
import cc.ivera.alop.crm.api.rpc.CrmInternalRpcService.ViewingRecord;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.apache.dubbo.rpc.RpcException;

/**
 * Fail-closed Dubbo 3 Triple client implementing {@link CrmClient}.
 *
 * <p>Only {@code found=false} maps to empty; rejected internal credentials surface as
 * {@code INTERNAL_AUTH_FAILED} and transport/protocol faults as {@code DEPENDENCY_UNAVAILABLE}.
 */
public class DubboCrmClient implements CrmClient {

  private final CrmInternalRpcService rpcService;

  public DubboCrmClient(CrmInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public Optional<CustomerDto> findCustomer(long tenantId, long customerId) {
    try {
      CustomerReply reply = RpcTenantContext.withTenant(
          tenantId, () -> rpcService.findCustomer(tenantId, customerId));
      if (reply == null) {
        throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
      }
      if (!reply.found() || reply.customer() == null) {
        return Optional.empty();
      }
      return Optional.of(toCustomerDto(reply.customer()));
    } catch (RpcException ex) {
      throw translateRpcException(ex);
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
    }
  }

  @Override
  public Customer360Dto getCustomer360(long tenantId, long customerId) {
    try {
      Customer360Reply reply = RpcTenantContext.withTenant(
          tenantId, () -> rpcService.getCustomer360(tenantId, customerId));
      if (reply == null) {
        throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
      }
      List<OpportunityDto> opps = new ArrayList<>();
      if (reply.opportunities() != null) {
        for (OpportunityRecord r : reply.opportunities()) {
          opps.add(new OpportunityDto(
              r.id(),
              r.tenantId(),
              r.opportunityNo(),
              r.customerId(),
              r.opportunityType(),
              OpportunityStage.valueOf(r.stage() == null ? "NEW" : r.stage()),
              r.lostReasonCode(),
              r.lostReason(),
              r.ownerUserId(),
              r.version(),
              r.stageEnterAtIso() == null ? null : Instant.parse(r.stageEnterAtIso())));
        }
      }
      List<ViewingDto> viewings = new ArrayList<>();
      if (reply.viewings() != null) {
        for (ViewingRecord r : reply.viewings()) {
          viewings.add(new ViewingDto(
              r.id(),
              r.tenantId(),
              r.viewingNo(),
              r.customerId(),
              r.opportunityId(),
              r.appointmentTimeIso() == null ? null : Instant.parse(r.appointmentTimeIso()),
              r.advisorId(),
              ViewingStatus.valueOf(r.status() == null ? "PENDING" : r.status()),
              r.intentionLevel(),
              r.customerFeedback(),
              r.completedAtIso() == null ? null : Instant.parse(r.completedAtIso())));
        }
      }
      List<QuotationDto> quotations = new ArrayList<>();
      if (reply.quotations() != null) {
        for (QuotationRecord r : reply.quotations()) {
          quotations.add(new QuotationDto(
              r.id(),
              r.tenantId(),
              r.quotationNo(),
              r.customerId(),
              r.opportunityId(),
              r.currentVersionNo(),
              QuotationStatus.valueOf(r.status() == null ? "DRAFT" : r.status()),
              r.version(),
              null));
        }
      }
      return new Customer360Dto(
          reply.tenantId(),
          reply.customerId(),
          reply.customer() == null ? null : toCustomerDto(reply.customer()),
          opps,
          viewings,
          quotations);
    } catch (RpcException ex) {
      throw translateRpcException(ex);
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
    }
  }

  private static CustomerDto toCustomerDto(CustomerRecord r) {
    return new CustomerDto(
        r.id(),
        r.tenantId(),
        r.customerNo(),
        r.customerType(),
        r.customerName(),
        r.email(),
        r.ownerUserId(),
        r.ownerTeamId(),
        CustomerStatus.valueOf(r.status() == null ? "ACTIVE" : r.status()),
        r.mergedToCustomerId(),
        r.version());
  }

  private static BusinessException translateRpcException(RpcException ex) {
    if (ex.isForbidden()
        || (ex.getMessage() != null
            && (ex.getMessage().contains("INTERNAL_TOKEN_REQUIRED")
                || ex.getMessage().contains("INTERNAL_TENANT_REQUIRED")))) {
      return new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
    }
    return new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
  }
}
