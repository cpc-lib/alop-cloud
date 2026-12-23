package com.company.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

/** MyBatis persistence entity for table agreement. */
public class AgreementEntity {
  public long id;
  public long tenantId;
  public String agreementNo;
  public String agreementType;
  public long customerId;
  public long sourceQuotationVersionId;
  public long sourceReservationId;
  public Long previousAgreementId;
  public Instant signTime;
  public Instant startTime;
  public Instant endTime;
  public String currency;
  public BigDecimal totalAmount;
  public BigDecimal depositAmount;
  public String status;
  public String expiryStage;
  public String workflowInstanceId;
  public int version;
  public Instant createdAt;
  public Instant updatedAt;
}
