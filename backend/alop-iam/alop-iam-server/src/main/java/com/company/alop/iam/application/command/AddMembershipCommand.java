package com.company.alop.iam.application.command;

import java.util.List;

/** Command to add a user membership to a tenant. */
public record AddMembershipCommand(
    long tenantId,
    long userId,
    Long primaryOrgId,
    List<Long> roleIds,
    String invitationToken) {

  public AddMembershipCommand {
    if (tenantId <= 0 || userId <= 0) {
      throw new IllegalArgumentException("tenantId and userId must be positive");
    }
    roleIds = roleIds == null ? List.of() : List.copyOf(roleIds);
  }
}
