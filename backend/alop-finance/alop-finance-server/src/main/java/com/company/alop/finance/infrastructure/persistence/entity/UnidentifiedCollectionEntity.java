package com.company.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

public class UnidentifiedCollectionEntity {
  public long id;
  public long tenantId;
  public String sourceType;
  public long sourceId;
  public String payerNameRaw;
  public String currency;
  public BigDecimal amount;
  public Instant receivedAt;
  public String status;
  public Long claimedCustomerId;
  public Long claimedAgreementId;
  public Long resultingCollectionId;
  public Long claimedBy;
  public Instant claimedAt;
  public String claimReason;
  public int version;
}
