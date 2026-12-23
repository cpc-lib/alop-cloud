package com.company.alop.crm.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

/** Stable business errors for the CRM bounded context. */
public final class CrmErrors {

  public static final ErrorDefinition NOT_FOUND =
      new ErrorDefinition("CRM_NOT_FOUND", 404, false, "CRM record not found");
  public static final ErrorDefinition INVALID_STATE_TRANSITION =
      new ErrorDefinition("CRM_INVALID_STATE_TRANSITION", 409, false,
          "CRM state transition is not allowed");
  public static final ErrorDefinition INVALID_ARGUMENT =
      new ErrorDefinition("CRM_INVALID_ARGUMENT", 400, false, "CRM argument is invalid");
  public static final ErrorDefinition DUPLICATE =
      new ErrorDefinition("CRM_DUPLICATE", 409, false, "CRM business key already exists");
  public static final ErrorDefinition CUSTOMER_BLACKLISTED =
      new ErrorDefinition("CRM_CUSTOMER_BLACKLISTED", 409, false,
          "Blacklisted customer requires override approval");
  public static final ErrorDefinition BELOW_FLOOR_PRICE =
      new ErrorDefinition("CRM_QUOTATION_BELOW_FLOOR", 409, false,
          "Quotation price is below floor price without special approval");
  public static final ErrorDefinition QUOTATION_EXPIRED =
      new ErrorDefinition("CRM_QUOTATION_EXPIRED", 409, false, "Quotation has expired");
  public static final ErrorDefinition MERGE_CONFLICT =
      new ErrorDefinition("CRM_MERGE_CONFLICT", 409, false,
          "Customer merge conflicts with target or current status");
  public static final ErrorDefinition IMMUTABLE_VERSION =
      new ErrorDefinition("CRM_QUOTATION_IMMUTABLE", 409, false,
          "Sent or approved quotation version is immutable; create a new version");

  private CrmErrors() {}
}
