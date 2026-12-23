package com.company.alop.agreement.infrastructure.integration;

import com.company.alop.agreement.api.client.AgreementClient;
import com.company.alop.agreement.api.dto.AgreementView;
import com.company.alop.agreement.api.dto.HandoverDto;
import com.company.alop.agreement.application.assembler.AgreementAssembler;
import com.company.alop.agreement.application.query.AgreementQueries;
import com.company.alop.agreement.application.query.AgreementQueryHandler;
import com.company.alop.agreement.domain.repository.AgreementRepository;
import com.company.alop.agreement.domain.repository.HandoverRepository;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** In-process implementation of the published AgreementClient contract. */
public class AgreementClientAdapter implements AgreementClient {

  private final AgreementQueryHandler queryHandler;
  private final AgreementRepository agreementRepository;
  private final HandoverRepository handoverRepository;

  public AgreementClientAdapter(
      AgreementQueryHandler queryHandler,
      AgreementRepository agreementRepository,
      HandoverRepository handoverRepository) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
    this.agreementRepository = Objects.requireNonNull(agreementRepository, "agreementRepository must not be null");
    this.handoverRepository = Objects.requireNonNull(handoverRepository, "handoverRepository must not be null");
  }

  @Override
  public Optional<AgreementView> findById(long tenantId, long agreementId) {
    return agreementRepository.findById(tenantId, agreementId).map(AgreementAssembler::toView);
  }

  @Override
  public List<AgreementView> listByCustomer(long tenantId, long customerId) {
    return queryHandler.listCustomerAgreements(
        new AgreementQueries.ListCustomerAgreementsQuery(tenantId, customerId));
  }

  @Override
  public Optional<HandoverDto> findHandover(long tenantId, long handoverId) {
    return handoverRepository.findById(tenantId, handoverId).map(AgreementAssembler::toDto);
  }
}
