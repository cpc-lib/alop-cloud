package com.company.alop.organization.application.command;

import java.time.Instant;

/**
 * Command to assign a tenant membership to a management team with an effective window.
 */
public record AddTeamMemberCommand(
    long tenantId,
    long teamId,
    long membershipId,
    String roleCode,
    Instant effectiveFrom,
    Instant effectiveTo) {
}
