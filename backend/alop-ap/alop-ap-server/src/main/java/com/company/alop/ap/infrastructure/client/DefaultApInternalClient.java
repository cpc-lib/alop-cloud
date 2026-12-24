package com.company.alop.ap.infrastructure.client;

import com.company.alop.ap.api.client.ApInternalClient;
import com.company.alop.ap.application.service.ApPayableService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;

/**
 * In-process adapter implementing {@link ApInternalClient} backed by {@link ApPayableService}.
 */
public class DefaultApInternalClient implements ApInternalClient {
  private final ApPayableService payableService;

  public DefaultApInternalClient(ApPayableService payableService) {
    this.payableService = Objects.requireNonNull(payableService, "payableService must not be null");
  }

  @Override
  public SourcePayableResult createSourcePayable(CreateSourcePayableRequest request) {
    Objects.requireNonNull(request, "request must not be null");
    try {
      long payableId = payableService.createPayable(
          request.tenantId(),
          request.payableNo(),
          request.supplierId(),
          request.sourceType(),
          request.sourceId(),
          request.currency(),
          request.originalAmount(),
          request.dueDate());
      return new SourcePayableResult(payableId, request.payableNo(), true);
    } catch (SQLException ex) {
      throw new IllegalStateException("failed to create source payable in AP", ex);
    }
  }

  @Override
  public Optional<PayableSummaryDto> findPayableById(long tenantId, long payableId) {
    try {
      return payableService.listPayables(tenantId, null, null).stream()
          .filter(p -> p.id() == payableId)
          .findFirst()
          .map(p -> new PayableSummaryDto(
              p.id(), p.tenantId(), p.supplierId(), p.sourceType(), p.sourceId(),
              p.currency(), p.outstandingAmount(), p.status()));
    } catch (SQLException ex) {
      throw new IllegalStateException("failed to query AP payable", ex);
    }
  }

  @Override
  public Optional<BigDecimal> findOutstandingAmount(long tenantId, long payableId) {
    try {
      return Optional.ofNullable(payableService.findOutstanding(tenantId, payableId));
    } catch (SQLException ex) {
      throw new IllegalStateException("failed to query AP payable outstanding amount", ex);
    }
  }
}
