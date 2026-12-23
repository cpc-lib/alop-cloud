package com.company.alop.finance.api.client;

import com.company.alop.finance.api.dto.Finance360Dto;
import com.company.alop.finance.api.dto.ReceivableDto;
import java.util.Optional;

/** Published read contracts for consumers that need authoritative finance data. */
public interface FinanceClient {

  Optional<ReceivableDto> findReceivable(long tenantId, long receivableId);

  Finance360Dto getFinance360(long tenantId, long customerId);
}
