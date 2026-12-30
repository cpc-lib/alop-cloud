package cc.ivera.alop.crm.infrastructure.persistence.entity;

import java.time.Instant;

public class LeadEntity {
  public long id;
  public long tenantId;
  public String leadNo;
  public String source;
  public String name;
  public String phoneCiphertext;
  public String phoneHash;
  public String email;
  public String company;
  public String requirement;
  public Long ownerUserId;
  public Long ownerTeamId;
  public String status;
  public Instant firstContactDueAt;
  public Instant firstContactAt;
  public int version;
  public int expectedVersion;
  public Instant createdAt;
  public Instant updatedAt;
}
