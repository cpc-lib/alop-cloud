package com.company.alop.iam.domain.permission;

import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;

/** Platform-scoped permission catalog entry. */
public record PlatformPermission(long permissionId, String permissionCode, boolean active) {
  public PlatformPermission {
    if (permissionId <= 0) {
      throw new IamDomainException(
          IamErrorCodes.INVALID_IDENTIFIER, 400, "platform permissionId must be positive");
    }
    if (permissionCode == null || permissionCode.isBlank()) {
      throw new IamDomainException(
          IamErrorCodes.INVALID_IDENTIFIER, 400, "platform permissionCode is required");
    }
    permissionCode = permissionCode.trim();
  }
}
