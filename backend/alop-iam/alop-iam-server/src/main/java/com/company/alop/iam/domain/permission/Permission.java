package com.company.alop.iam.domain.permission;

import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;

/** Tenant permission catalog entry. */
public record Permission(
    long permissionId,
    String permissionCode,
    String permissionName,
    String moduleCode,
    boolean active) {

  public Permission {
    if (permissionId <= 0) {
      throw new IamDomainException(IamErrorCodes.INVALID_IDENTIFIER, 400, "permissionId must be positive");
    }
    if (permissionCode == null || permissionCode.isBlank()) {
      throw new IamDomainException(IamErrorCodes.INVALID_IDENTIFIER, 400, "permissionCode is required");
    }
    permissionCode = permissionCode.trim();
    permissionName = permissionName == null || permissionName.isBlank() ? permissionCode : permissionName.trim();
    moduleCode = moduleCode == null || moduleCode.isBlank() ? "default" : moduleCode.trim();
  }
}
