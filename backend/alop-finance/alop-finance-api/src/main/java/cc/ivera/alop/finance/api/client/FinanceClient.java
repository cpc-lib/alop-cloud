package cc.ivera.alop.finance.api.client;

import cc.ivera.alop.finance.api.dto.Finance360Dto;
import cc.ivera.alop.finance.api.dto.ReceivableDto;
import java.util.Optional;

/** Published read contracts for consumers that need authoritative finance data. */
public interface FinanceClient {

  Optional<ReceivableDto> findReceivable(long tenantId, long receivableId);

  Finance360Dto getFinance360(long tenantId, long customerId);
}
