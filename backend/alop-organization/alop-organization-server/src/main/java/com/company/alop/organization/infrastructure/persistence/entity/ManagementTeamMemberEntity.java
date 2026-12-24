package com.company.alop.organization.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring table {@code management_team_member}.
 */
public record ManagementTeamMemberEntity(
    long id,
    long tenantId,
    long teamId,
    long membershipId,
    String roleCode,
    LocalDateTime effectiveFrom,
    LocalDateTime effectiveTo,
    String status) {
}
