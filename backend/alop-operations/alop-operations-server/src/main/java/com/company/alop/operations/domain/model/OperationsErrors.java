package com.company.alop.operations.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

/** Stable business errors for the operations bounded context. */
public final class OperationsErrors {

  public static final ErrorDefinition NOT_FOUND =
      new ErrorDefinition("OPERATIONS_NOT_FOUND", 404, false, "Operations record not found");
  public static final ErrorDefinition INVALID_STATE_TRANSITION =
      new ErrorDefinition("OPERATIONS_INVALID_STATE_TRANSITION", 409, false,
          "Operations state transition is not allowed");
  public static final ErrorDefinition INVALID_ARGUMENT =
      new ErrorDefinition("OPERATIONS_INVALID_ARGUMENT", 400, false, "Operations argument is invalid");
  public static final ErrorDefinition DUPLICATE_WORK_ORDER =
      new ErrorDefinition("OPERATIONS_DUPLICATE_WORK_ORDER", 409, false,
          "Work order number or external ticket already exists");
  public static final ErrorDefinition LEASE_PROTECTED =
      new ErrorDefinition("OPERATIONS_LEASE_PROTECTED", 409, false,
          "Maintenance cannot silently break an existing active lease");
  public static final ErrorDefinition SCHEDULE_CONFLICT =
      new ErrorDefinition("OPERATIONS_SCHEDULE_CONFLICT", 409, false,
          "Renovation conflicts with an existing resource schedule");
  public static final ErrorDefinition HANDOVER_INCOMPLETE =
      new ErrorDefinition("OPERATIONS_HANDOVER_INCOMPLETE", 409, false,
          "Handover utility readings, evidence or parking facts are incomplete");
  public static final ErrorDefinition SLA_POLICY_INVALID =
      new ErrorDefinition("OPERATIONS_SLA_POLICY_INVALID", 400, false, "SLA policy is invalid");

  private OperationsErrors() {}
}
