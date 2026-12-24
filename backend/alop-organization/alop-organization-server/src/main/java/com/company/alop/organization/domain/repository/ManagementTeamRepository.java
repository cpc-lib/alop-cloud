package com.company.alop.organization.domain.repository;

import com.company.alop.organization.domain.managementteam.ManagementTeam;
import com.company.alop.organization.domain.managementteam.ManagementTeamMember;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Domain repository port for {@link ManagementTeam} aggregates and members.
 */
public interface ManagementTeamRepository {

  void save(ManagementTeam team);

  Optional<ManagementTeam> findById(long tenantId, long teamId);

  List<ManagementTeam> listByTenant(long tenantId);

  void saveMember(ManagementTeamMember member);

  List<Long> findActiveTeamIdsForMembership(long tenantId, long membershipId, Instant now);
}
