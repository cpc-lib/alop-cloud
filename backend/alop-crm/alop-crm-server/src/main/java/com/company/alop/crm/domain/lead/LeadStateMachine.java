package com.company.alop.crm.domain.lead;

import com.company.alop.crm.api.enums.LeadStatus;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.crm.domain.model.CrmErrors;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Frozen Lead state machine. */
public final class LeadStateMachine {

  private static final Map<LeadStatus, Set<LeadStatus>> ALLOWED = new EnumMap<>(LeadStatus.class);

  static {
    ALLOWED.put(LeadStatus.NEW, EnumSet.of(LeadStatus.CONTACTING, LeadStatus.INVALID));
    ALLOWED.put(LeadStatus.CONTACTING, EnumSet.of(LeadStatus.QUALIFIED, LeadStatus.INVALID));
    ALLOWED.put(LeadStatus.QUALIFIED, EnumSet.of(LeadStatus.CONVERTED, LeadStatus.INVALID));
    ALLOWED.put(LeadStatus.CONVERTED, EnumSet.noneOf(LeadStatus.class));
    ALLOWED.put(LeadStatus.INVALID, EnumSet.noneOf(LeadStatus.class));
  }

  private LeadStateMachine() {}

  public static boolean canTransition(LeadStatus current, LeadStatus target) {
    return current != null && target != null
        && ALLOWED.getOrDefault(current, EnumSet.noneOf(LeadStatus.class)).contains(target);
  }

  public static LeadStatus transition(LeadStatus current, LeadStatus target) {
    if (!canTransition(current, target)) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    return target;
  }
}
