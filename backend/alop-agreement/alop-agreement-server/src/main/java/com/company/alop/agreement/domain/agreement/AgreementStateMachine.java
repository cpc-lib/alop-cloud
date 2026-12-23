package com.company.alop.agreement.domain.agreement;

import com.company.alop.agreement.api.enums.AgreementStatus;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Frozen agreement state machine from agreement STATE-MACHINE.md. */
public final class AgreementStateMachine {

  private static final Map<AgreementStatus, Set<AgreementStatus>> ALLOWED =
      new EnumMap<>(AgreementStatus.class);

  static {
    ALLOWED.put(AgreementStatus.DRAFT, EnumSet.of(AgreementStatus.PENDING_APPROVAL));
    ALLOWED.put(AgreementStatus.PENDING_APPROVAL,
        EnumSet.of(AgreementStatus.APPROVED, AgreementStatus.DRAFT));
    ALLOWED.put(AgreementStatus.APPROVED, EnumSet.of(AgreementStatus.WAITING_SIGNATURE));
    ALLOWED.put(AgreementStatus.WAITING_SIGNATURE, EnumSet.of(AgreementStatus.SIGNED));
    ALLOWED.put(AgreementStatus.SIGNED, EnumSet.of(AgreementStatus.EFFECTIVE));
    ALLOWED.put(AgreementStatus.EFFECTIVE,
        EnumSet.of(AgreementStatus.EXPIRING, AgreementStatus.TERMINATING));
    ALLOWED.put(AgreementStatus.EXPIRING,
        EnumSet.of(AgreementStatus.EXPIRED, AgreementStatus.TERMINATING));
    ALLOWED.put(AgreementStatus.EXPIRED, EnumSet.of(AgreementStatus.CLOSED));
    ALLOWED.put(AgreementStatus.TERMINATING, EnumSet.of(AgreementStatus.TERMINATED));
    ALLOWED.put(AgreementStatus.TERMINATED, EnumSet.of(AgreementStatus.CLOSED));
    ALLOWED.put(AgreementStatus.CLOSED, EnumSet.noneOf(AgreementStatus.class));
  }

  private AgreementStateMachine() {}

  public static boolean canTransition(AgreementStatus current, AgreementStatus target) {
    if (current == null || target == null) return false;
    return ALLOWED.getOrDefault(current, EnumSet.noneOf(AgreementStatus.class)).contains(target);
  }

  public static Set<AgreementStatus> nextStates(AgreementStatus current) {
    if (current == null) return Set.of();
    return Set.copyOf(ALLOWED.getOrDefault(current, EnumSet.noneOf(AgreementStatus.class)));
  }
}
