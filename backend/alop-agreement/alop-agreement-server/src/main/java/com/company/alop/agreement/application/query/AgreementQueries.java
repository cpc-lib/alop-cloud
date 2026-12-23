package com.company.alop.agreement.application.query;

import com.company.alop.agreement.api.dto.AgreementView;
import java.time.Instant;
import java.util.List;

/** Agreement read-side queries. */
public final class AgreementQueries {

  private AgreementQueries() {}

  public record GetAgreementQuery(long tenantId, long agreementId) {}

  public record ListCustomerAgreementsQuery(long tenantId, long customerId) {}

  public record ListAgreementPartiesQuery(
      long tenantId, long agreementId, boolean includeRemoved) {}

  public record Agreement360Query(long tenantId, long agreementId) {}

  public record ListExpiringAgreementsQuery(long tenantId, Instant fromInclusive, Instant toExclusive) {}

  public record HandoverQuery(long tenantId, long handoverId) {}

  public record ResourceTransferQuery(long tenantId, long agreementId) {}

  public record Agreement360View(
      AgreementView agreement,
      List<ResourceTransferView> resourceTransfers,
      List<HandoverView> handovers) {}

  public record ResourceTransferView(
      long id, String transferNo, long agreementId, long fromResourceUnitId,
      long toResourceUnitId, Instant requestedEffectiveAt, String status, int version) {}

  public record HandoverView(
      long id, String handoverNo, long agreementId, String handoverType, String status) {}
}
