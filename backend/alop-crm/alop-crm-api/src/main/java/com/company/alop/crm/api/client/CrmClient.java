package com.company.alop.crm.api.client;

import com.company.alop.crm.api.dto.Customer360Dto;
import com.company.alop.crm.api.dto.CustomerDto;
import java.util.Optional;

/** Published read contracts for consumers that need authoritative CRM data. */
public interface CrmClient {

  Optional<CustomerDto> findCustomer(long tenantId, long customerId);

  Customer360Dto getCustomer360(long tenantId, long customerId);
}
