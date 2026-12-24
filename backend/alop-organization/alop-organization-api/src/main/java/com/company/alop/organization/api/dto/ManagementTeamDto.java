package com.company.alop.organization.api.dto;

/**
 * Projection of a management team aggregate.
 */
public record ManagementTeamDto(
    long id,
    long tenantId,
    String teamCode,
    String teamName,
    String status,
    int version) {
}
