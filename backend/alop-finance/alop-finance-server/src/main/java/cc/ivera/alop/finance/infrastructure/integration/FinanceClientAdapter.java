package cc.ivera.alop.finance.infrastructure.integration;

import cc.ivera.alop.finance.api.client.FinanceClient;
import cc.ivera.alop.finance.api.dto.Finance360Dto;
import cc.ivera.alop.finance.api.dto.ReceivableDto;
import cc.ivera.alop.finance.application.query.FinanceQueries;
import cc.ivera.alop.finance.application.query.FinanceQueryHandler;
import java.util.Objects;
import java.util.Optional;

/** In-process adapter exposing finance read queries through the published API contract. */
public class FinanceClientAdapter implements FinanceClient {

  private final FinanceQueryHandler queryHandler;

  public FinanceClientAdapter(FinanceQueryHandler queryHandler) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
  }

  @Override
  public Optional<ReceivableDto> findReceivable(long tenantId, long receivableId) {
    return queryHandler.findReceivable(tenantId, receivableId);
  }

  @Override
  public Finance360Dto getFinance360(long tenantId, long customerId) {
    return queryHandler.finance360(new FinanceQueries.Finance360Query(tenantId, customerId));
  }
}
