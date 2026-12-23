package com.company.alop.agreement.infrastructure.persistence.entity;

import java.time.Instant;

/** MyBatis persistence entity for signature_process. */
public class SignatureProcessEntity {
  public long id;
  public long tenantId;
  public long agreementId;
  public String provider;
  public String providerProcessNo;
  public String status;
  public Long signedFileId;
  public String fileSha256;
  public Instant createdAt;
  public Instant updatedAt;
}
