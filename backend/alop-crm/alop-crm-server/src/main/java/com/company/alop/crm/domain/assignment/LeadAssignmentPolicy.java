package com.company.alop.crm.domain.assignment;

import com.company.alop.crm.domain.lead.Lead;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.crm.domain.model.CrmErrors;
import java.time.Instant;
import java.util.Objects;

/** Assignment policy guarding lead ownership and first-contact SLA. */
public final class LeadAssignmentPolicy {

  private LeadAssignmentPolicy() {}

  public static void assign(Lead lead, long ownerUserId, Long ownerTeamId, Instant now) {
    Objects.requireNonNull(lead, "lead must not be null");
    if (ownerUserId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    lead.assign(ownerUserId, ownerTeamId, now);
  }

  public static boolean firstContactOverdue(Lead lead, Instant now) {
    return lead != null && lead.firstContactAt == null && lead.firstContactDueAt != null
        && now.isAfter(lead.firstContactDueAt);
  }
}
