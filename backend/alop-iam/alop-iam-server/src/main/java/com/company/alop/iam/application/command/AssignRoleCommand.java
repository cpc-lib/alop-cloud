package com.company.alop.iam.application.command;

/** Command to assign a tenant-scoped role to a tenant membership. */
public record AssignRoleCommand(
    long tenantId,
    long membershipId,
    long roleId,
    int expectedVersion) {

  public AssignRoleCommand {
    if (tenantId <= 0 || membershipId <= 0 || roleId <= 0) {
      throw new IllegalArgumentException("tenantId, membershipId, and roleId must be positive");
    }
    if (expectedVersion < 0) {
      throw new IllegalArgumentException("expectedVersion must not be negative");
    }
  }
}
