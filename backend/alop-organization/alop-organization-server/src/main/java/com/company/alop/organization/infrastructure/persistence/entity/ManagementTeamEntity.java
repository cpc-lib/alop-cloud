package com.company.alop.organization.infrastructure.persistence.entity;

/**
 * Persistence entity mirroring table {@code management_team}.
 */
public record ManagementTeamEntity(
    long id,
    long tenantId,
    String teamCode,
    String teamName,
    String status,
    int version) {
}
