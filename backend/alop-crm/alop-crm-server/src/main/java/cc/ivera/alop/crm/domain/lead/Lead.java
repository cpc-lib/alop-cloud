package cc.ivera.alop.crm.domain.lead;

import cc.ivera.alop.crm.api.enums.LeadStatus;
import cc.ivera.alop.crm.domain.model.CrmErrors;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** CRM lead aggregate root. */
public class Lead {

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
  public LeadStatus status;
  public Instant firstContactDueAt;
  public Instant firstContactAt;
  public int version;
  public transient int persistedVersion;
  public Instant createdAt;
  public Instant updatedAt;

  public static Lead create(
      long id, long tenantId, String leadNo, String source, String name,
      String phoneCiphertext, String phoneHash, String email, String company,
      String requirement, Long ownerUserId, Long ownerTeamId, Instant now) {
    if (id <= 0 || tenantId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (leadNo == null || leadNo.isBlank() || source == null || source.isBlank()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(now, "now must not be null");
    Lead lead = new Lead();
    lead.id = id;
    lead.tenantId = tenantId;
    lead.leadNo = leadNo.trim();
    lead.source = source.trim();
    lead.name = name;
    lead.phoneCiphertext = phoneCiphertext;
    lead.phoneHash = phoneHash;
    lead.email = email;
    lead.company = company;
    lead.requirement = requirement;
    lead.ownerUserId = ownerUserId;
    lead.ownerTeamId = ownerTeamId;
    lead.status = LeadStatus.NEW;
    lead.firstContactDueAt = now.plusSeconds(24 * 3600);
    lead.version = 0;
    lead.createdAt = now;
    lead.updatedAt = now;
    return lead;
  }

  public static Lead rehydrate(
      long id, long tenantId, String leadNo, String source, String name,
      String phoneCiphertext, String phoneHash, String email, String company,
      String requirement, Long ownerUserId, Long ownerTeamId, LeadStatus status,
      Instant firstContactDueAt, Instant firstContactAt, int version,
      Instant createdAt, Instant updatedAt) {
    Lead lead = new Lead();
    lead.id = id;
    lead.tenantId = tenantId;
    lead.leadNo = leadNo;
    lead.source = source;
    lead.name = name;
    lead.phoneCiphertext = phoneCiphertext;
    lead.phoneHash = phoneHash;
    lead.email = email;
    lead.company = company;
    lead.requirement = requirement;
    lead.ownerUserId = ownerUserId;
    lead.ownerTeamId = ownerTeamId;
    lead.status = status;
    lead.firstContactDueAt = firstContactDueAt;
    lead.firstContactAt = firstContactAt;
    lead.version = version;
    lead.persistedVersion = version;
    lead.createdAt = createdAt;
    lead.updatedAt = updatedAt;
    return lead;
  }

  public void assign(Long ownerUserId, Long ownerTeamId, Instant now) {
    if (ownerUserId != null && ownerUserId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    this.ownerUserId = ownerUserId;
    this.ownerTeamId = ownerTeamId;
    touch(now);
  }

  public void startContact(Instant now) {
    transition(LeadStatus.CONTACTING, now);
    if (firstContactAt == null) {
      firstContactAt = now;
    }
  }

  public void qualify(Instant now) {
    transition(LeadStatus.QUALIFIED, now);
  }

  public void convert(Instant now) {
    transition(LeadStatus.CONVERTED, now);
  }

  public void invalidate(Instant now) {
    transition(LeadStatus.INVALID, now);
  }

  private void transition(LeadStatus target, Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    this.status = LeadStateMachine.transition(this.status, target);
    touch(now);
  }

  private void touch(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    this.version++;
    this.updatedAt = now;
  }
}
