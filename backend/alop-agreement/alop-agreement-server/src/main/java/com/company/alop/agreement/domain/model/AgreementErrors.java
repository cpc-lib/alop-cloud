package com.company.alop.agreement.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

/** Stable agreement domain error codes aligned with the frozen error registries. */
public final class AgreementErrors {

  private AgreementErrors() {}

  public static final ErrorDefinition AGREEMENT_NOT_FOUND =
      new ErrorDefinition("AGREEMENT_NOT_FOUND", 404, false, "Agreement not found");

  public static final ErrorDefinition AGREEMENT_INVALID_STATE =
      new ErrorDefinition("AGREEMENT_INVALID_STATE", 409, false, "Agreement state does not allow this operation");

  public static final ErrorDefinition AGREEMENT_ALREADY_SIGNED =
      new ErrorDefinition("AGREEMENT_ALREADY_SIGNED", 409, false, "Agreement has already been signed");

  public static final ErrorDefinition AGREEMENT_NOT_CLOSABLE =
      new ErrorDefinition("AGREEMENT_NOT_CLOSABLE", 409, false, "Agreement closure prerequisites are not complete");

  public static final ErrorDefinition AGREEMENT_PARTY_INVALID =
      new ErrorDefinition("AGREEMENT_PARTY_INVALID", 409, false, "Agreement party configuration is invalid");

  public static final ErrorDefinition AGREEMENT_SNAPSHOT_IMMUTABLE =
      new ErrorDefinition("AGREEMENT_SNAPSHOT_IMMUTABLE", 409, false, "Signed agreement snapshot is immutable");

  public static final ErrorDefinition AGREEMENT_SIGNATURE_INVALID =
      new ErrorDefinition("AGREEMENT_SIGNATURE_INVALID", 409, false, "Signature process state is invalid");

  public static final ErrorDefinition AGREEMENT_CHANGE_INVALID =
      new ErrorDefinition("AGREEMENT_CHANGE_INVALID", 409, false, "Agreement change state is invalid");

  public static final ErrorDefinition AGREEMENT_HANDOVER_INVALID =
      new ErrorDefinition("AGREEMENT_HANDOVER_INVALID", 409, false, "Handover order state is invalid");

  public static final ErrorDefinition AGREEMENT_RENEWAL_INVALID =
      new ErrorDefinition("AGREEMENT_RENEWAL_INVALID", 409, false, "Renewal priority state is invalid");

  public static final ErrorDefinition AGREEMENT_SIGN_SAGA_INVALID =
      new ErrorDefinition("AGREEMENT_SIGN_SAGA_INVALID", 409, false, "Agreement sign saga state is invalid");

  public static final ErrorDefinition RESOURCE_TRANSFER_INVALID_STATE =
      new ErrorDefinition("RESOURCE_TRANSFER_INVALID_STATE", 409, false, "Resource transfer state does not allow this operation");

  public static final ErrorDefinition RESOURCE_TRANSFER_TARGET_CONFLICT =
      new ErrorDefinition("RESOURCE_TRANSFER_TARGET_CONFLICT", 409, false, "Resource transfer target is unavailable");

  public static final ErrorDefinition RESOURCE_TRANSFER_SAME_RESOURCE =
      new ErrorDefinition("RESOURCE_TRANSFER_SAME_RESOURCE", 400, false, "Source and target resource must differ");
}
