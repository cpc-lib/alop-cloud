package com.company.alop.organization.domain.model;

/**
 * Stable business error codes for the {@code alop-organization} bounded context.
 */
public enum OrganizationErrorCode {
  ORG_INVALID_INPUT(400, "Invalid organization request"),
  ORG_NOT_FOUND(404, "Organization unit not found"),
  ORG_PARENT_NOT_FOUND(404, "Parent organization unit not found"),
  ORG_CYCLE_DETECTED(409, "Organization hierarchy cycle detected"),
  ORG_CROSS_TENANT_FORBIDDEN(403, "Cross-tenant organization access is forbidden"),
  ORG_STATUS_INVALID_TRANSITION(409, "Invalid organization unit status transition"),
  TEAM_NOT_FOUND(404, "Management team not found"),
  TEAM_VERSION_CONFLICT(409, "Management team optimistic version conflict"),
  TEAM_STATUS_INVALID_TRANSITION(409, "Invalid management team status transition"),
  ACL_CROSS_TENANT_FORBIDDEN(403, "Resource ACL never grants cross-tenant access"),
  OWNERSHIP_TRANSFER_INVALID(400, "Invalid ownership transfer"),
  OWNERSHIP_MEMBER_DISABLED_REQUIRES_TRANSFER(409, "Disabled member requires ownership transfer");

  private final int httpStatus;
  private final String defaultMessage;

  OrganizationErrorCode(int httpStatus, String defaultMessage) {
    this.httpStatus = httpStatus;
    this.defaultMessage = defaultMessage;
  }

  public int httpStatus() {
    return httpStatus;
  }

  public String defaultMessage() {
    return defaultMessage;
  }
}
