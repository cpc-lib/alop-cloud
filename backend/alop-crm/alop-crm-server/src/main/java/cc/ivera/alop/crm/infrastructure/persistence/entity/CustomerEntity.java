package cc.ivera.alop.crm.infrastructure.persistence.entity;

import java.time.Instant;

public class CustomerEntity {
  public long id;
  public long tenantId;
  public String customerNo;
  public String customerType;
  public String customerName;
  public String phoneCiphertext;
  public String phoneHash;
  public String email;
  public String companyName;
  public String source;
  public String customerLevel;
  public String creditLevel;
  public Long ownerUserId;
  public Long ownerTeamId;
  public String status;
  public Long mergedToCustomerId;
  public int version;
  public int expectedVersion;
  public Instant createdAt;
  public Instant updatedAt;
  public Instant emailVerifiedAt;
  public Instant phoneVerifiedAt;
}
