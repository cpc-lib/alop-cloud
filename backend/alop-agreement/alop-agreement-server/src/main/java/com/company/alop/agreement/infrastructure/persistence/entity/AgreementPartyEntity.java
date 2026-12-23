package com.company.alop.agreement.infrastructure.persistence.entity;

import java.time.Instant;

/** MyBatis persistence entity for agreement_party. */
public class AgreementPartyEntity {
  public long id;
  public long tenantId;
  public long agreementId;
  public String partyRole;
  public String partyType;
  public Long customerId;
  public Long organizationId;
  public String externalPartyRef;
  public String legalNameSnapshot;
  public String unifiedCreditCodeSnapshot;
  public String idNumberMaskedSnapshot;
  public String contactNameSnapshot;
  public String phoneMaskedSnapshot;
  public String emailMaskedSnapshot;
  public String addressSnapshot;
  public String bankNameSnapshot;
  public String bankAccountMaskedSnapshot;
  public String taxNoSnapshot;
  public Instant effectiveFrom;
  public Instant effectiveTo;
  public String status;
  public String sourceType;
  public Long sourceId;
  public int version;
  public Long createdBy;
  public Instant createdAt;
  public Long updatedBy;
  public Instant updatedAt;
}
