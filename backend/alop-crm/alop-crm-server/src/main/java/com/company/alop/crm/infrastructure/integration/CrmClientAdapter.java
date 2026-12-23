package com.company.alop.crm.infrastructure.integration;

import com.company.alop.crm.api.client.CrmClient;
import com.company.alop.crm.api.dto.Customer360Dto;
import com.company.alop.crm.api.dto.CustomerDto;
import com.company.alop.crm.application.query.CrmQueries;
import com.company.alop.crm.application.query.CrmQueryHandler;
import java.util.Objects;
import java.util.Optional;

/** In-process adapter exposing CRM read queries through the published API contract. */
public class CrmClientAdapter implements CrmClient {

  private final CrmQueryHandler queryHandler;

  public CrmClientAdapter(CrmQueryHandler queryHandler) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
  }

  @Override
  public Optional<CustomerDto> findCustomer(long tenantId, long customerId) {
    return queryHandler.getCustomer(new CrmQueries.GetCustomerQuery(tenantId, customerId));
  }

  @Override
  public Customer360Dto getCustomer360(long tenantId, long customerId) {
    return queryHandler.getCustomer360(new CrmQueries.Customer360Query(tenantId, customerId));
  }
}
