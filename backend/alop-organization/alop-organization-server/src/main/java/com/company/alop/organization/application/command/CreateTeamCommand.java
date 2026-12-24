package com.company.alop.organization.application.command;

/**
 * Command matching V7.0 SPEC {@code CreateTeam}.
 */
public record CreateTeamCommand(
    long tenantId,
    String teamCode,
    String teamName) {
}
