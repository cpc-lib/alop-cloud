package com.company.alop.ownersettlement.infrastructure.client;

import com.company.alop.ownersettlement.domain.eligibility.EligibleSourceFact;
import java.time.LocalDate;
import java.util.List;

/**
 * Port for re-fetching authoritative source facts from Finance/Billing/Operations at calculate time.
 * Events only trigger refresh; calculation input always comes from this authoritative port.
 */
public interface AuthoritativeSourceFactClient {
  List<EligibleSourceFact> fetchFacts(long tenantId, long ownerId, LocalDate periodStart, LocalDate periodEnd);
}
