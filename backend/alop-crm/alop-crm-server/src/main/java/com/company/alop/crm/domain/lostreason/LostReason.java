package com.company.alop.crm.domain.lostreason;

import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.framework.common.error.BusinessException;

/** Lost reason value object with stable code and description. */
public record LostReason(String code, String description) {

  public LostReason {
    if (code == null || code.isBlank()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
  }

  public static LostReason of(String code, String description) {
    return new LostReason(code.trim(), description);
  }
}
