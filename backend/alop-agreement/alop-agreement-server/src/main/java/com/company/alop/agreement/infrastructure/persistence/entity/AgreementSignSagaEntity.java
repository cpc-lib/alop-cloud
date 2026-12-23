package com.company.alop.agreement.infrastructure.persistence.entity;

import java.time.Instant;

/**
 * MyBatis entity for agreement_sign_process (persisted sign saga). Dedicated columns for saga
 * status/extensions are mapped into existing process_status/asset_commit_status/last_error fields.
 */
public class AgreementSignSagaEntity {
  public long id;
  public long tenantId;
  public long agreementId;
  public long reservationId;
  public String processStatus;
  public String assetCommitStatus;
  public String agreementCommitStatus;
  public int retryCount;
  public String lastError;
  public String requestId;
  public Instant updatedAt;
}
