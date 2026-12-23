package com.company.alop.crm.domain.opportunity;

import com.company.alop.crm.api.enums.OpportunityStage;
import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Frozen Opportunity pipeline state machine. */
public final class OpportunityStateMachine {

  private static final Map<OpportunityStage, Set<OpportunityStage>> ALLOWED =
      new EnumMap<>(OpportunityStage.class);

  static {
    ALLOWED.put(OpportunityStage.NEW, EnumSet.of(OpportunityStage.QUALIFIED, OpportunityStage.LOST));
    ALLOWED.put(OpportunityStage.QUALIFIED, EnumSet.of(OpportunityStage.MATCHING, OpportunityStage.LOST));
    ALLOWED.put(OpportunityStage.MATCHING, EnumSet.of(OpportunityStage.VIEWING, OpportunityStage.LOST));
    ALLOWED.put(OpportunityStage.VIEWING, EnumSet.of(OpportunityStage.QUOTATION, OpportunityStage.LOST));
    ALLOWED.put(OpportunityStage.QUOTATION, EnumSet.of(OpportunityStage.NEGOTIATION, OpportunityStage.LOST));
    ALLOWED.put(OpportunityStage.NEGOTIATION, EnumSet.of(OpportunityStage.RESERVATION, OpportunityStage.LOST));
    ALLOWED.put(OpportunityStage.RESERVATION, EnumSet.of(OpportunityStage.CONTRACTING, OpportunityStage.LOST));
    ALLOWED.put(OpportunityStage.CONTRACTING, EnumSet.of(OpportunityStage.WON, OpportunityStage.LOST));
    ALLOWED.put(OpportunityStage.WON, EnumSet.noneOf(OpportunityStage.class));
    ALLOWED.put(OpportunityStage.LOST, EnumSet.of(OpportunityStage.QUALIFIED));
  }

  private OpportunityStateMachine() {}

  public static boolean canTransition(OpportunityStage current, OpportunityStage target) {
    return current != null && target != null
        && ALLOWED.getOrDefault(current, EnumSet.noneOf(OpportunityStage.class)).contains(target);
  }

  public static OpportunityStage transition(OpportunityStage current, OpportunityStage target) {
    if (!canTransition(current, target)) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    return target;
  }
}
