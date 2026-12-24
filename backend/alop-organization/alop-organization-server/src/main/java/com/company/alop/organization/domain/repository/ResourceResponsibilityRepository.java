package com.company.alop.organization.domain.repository;

import com.company.alop.organization.domain.acl.ResourceAclGrant;
import com.company.alop.organization.domain.resourceresponsibility.OwnershipHistory;
import com.company.alop.organization.domain.resourceresponsibility.TeamResourceRelation;
import java.time.Instant;
import java.util.List;

/**
 * Domain repository port for team resource relations, resource ACL grants, and ownership history.
 */
public interface ResourceResponsibilityRepository {

  void saveTeamResourceRelation(TeamResourceRelation relation);

  boolean hasTeamResourceAccess(
      long tenantId, long membershipId, String resourceType, long resourceId, Instant now);

  void saveResourceAcl(ResourceAclGrant grant);

  boolean hasResourceAclGrant(
      long tenantId, long membershipId, String resourceType, long resourceId, String permissionCode, Instant now);

  void saveOwnershipHistory(OwnershipHistory history);

  List<OwnershipHistory> listOwnershipHistory(long tenantId, String businessType, long businessId);
}
