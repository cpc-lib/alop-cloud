package cc.ivera.alop.crm.interfaces.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.crm.api.client.CrmClient;
import cc.ivera.alop.crm.api.dto.Customer360Dto;
import cc.ivera.alop.crm.api.dto.CustomerDto;
import cc.ivera.alop.crm.api.dto.OpportunityDto;
import cc.ivera.alop.crm.api.enums.CustomerStatus;
import cc.ivera.alop.crm.api.enums.OpportunityStage;
import cc.ivera.alop.crm.api.rpc.CrmInternalRpcService;
import cc.ivera.alop.crm.infrastructure.client.DubboCrmClient;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.apache.dubbo.rpc.RpcException;
import org.junit.jupiter.api.Test;

class CrmDubboRpcClientTest {

  @Test
  void mapsCustomerAnd360AndPreservesAuthVsUnavailableFailureSemantics() {
    CustomerDto sample = new CustomerDto(
        501L, 100L, "C-501", "ENTERPRISE", "星河科技", "ops@xinghe.cn",
        42L, 7L, CustomerStatus.ACTIVE, null, 2);
    OpportunityDto opp = new OpportunityDto(
        601L, 100L, "OPP-601", 501L, "LEASE", OpportunityStage.QUALIFIED,
        null, null, 42L, 1, Instant.parse("2026-12-30T08:00:00Z"));
    CrmClient stubAdapter = new CrmClient() {
      @Override
      public Optional<CustomerDto> findCustomer(long tenantId, long customerId) {
        return (tenantId == 100L && customerId == 501L) ? Optional.of(sample) : Optional.empty();
      }

      @Override
      public Customer360Dto getCustomer360(long tenantId, long customerId) {
        return new Customer360Dto(tenantId, customerId, sample, List.of(opp), List.of(), List.of());
      }
    };

    CrmInternalRpcServiceImpl provider = new CrmInternalRpcServiceImpl(stubAdapter);
    DubboCrmClient client = new DubboCrmClient(provider);

    assertEquals("星河科技", client.findCustomer(100L, 501L).orElseThrow().customerName());
    assertTrue(client.findCustomer(100L, 999L).isEmpty());
    Customer360Dto c360 = client.getCustomer360(100L, 501L);
    assertEquals(1, c360.opportunities().size());
    assertEquals(OpportunityStage.QUALIFIED, c360.opportunities().get(0).stage());

    DubboCrmClient forbiddenClient = new DubboCrmClient(new CrmInternalRpcService() {
      @Override
      public CustomerReply findCustomer(long tenantId, long customerId) {
        throw new RpcException(RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
      }

      @Override
      public Customer360Reply getCustomer360(long tenantId, long customerId) {
        throw new RpcException(RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
      }
    });
    BusinessException authEx = assertThrows(
        BusinessException.class, () -> forbiddenClient.findCustomer(100L, 501L));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), authEx.error().code());

    DubboCrmClient timeoutClient = new DubboCrmClient(new CrmInternalRpcService() {
      @Override
      public CustomerReply findCustomer(long tenantId, long customerId) {
        throw new RpcException(RpcException.TIMEOUT_EXCEPTION, "timeout");
      }

      @Override
      public Customer360Reply getCustomer360(long tenantId, long customerId) {
        throw new RpcException(RpcException.NETWORK_EXCEPTION, "down");
      }
    });
    BusinessException depEx = assertThrows(
        BusinessException.class, () -> timeoutClient.findCustomer(100L, 501L));
    assertEquals(CommonErrors.DEPENDENCY_UNAVAILABLE.code(), depEx.error().code());
  }
}
