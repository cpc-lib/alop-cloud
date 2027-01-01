package cc.ivera.alop.framework.common.rpc;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Unified Dubbo 3 Triple internal RPC contract implemented by all 8 financial/contract domains
 * ({@code agreement}, {@code billing}, {@code tax}, {@code payment}, {@code finance},
 * {@code invoice}, {@code ap}, {@code owner-settlement}) under domain-specific Dubbo groups
 * ({@code alop-readiness-<domain>}) to report whether a tenant can safely finalize termination.
 */
public interface TenantTerminationReadinessRpcService {

  String GROUP_AGREEMENT = "alop-readiness-agreement";
  String GROUP_BILLING = "alop-readiness-billing";
  String GROUP_TAX = "alop-readiness-tax";
  String GROUP_PAYMENT = "alop-readiness-payment";
  String GROUP_FINANCE = "alop-readiness-finance";
  String GROUP_INVOICE = "alop-readiness-invoice";
  String GROUP_AP = "alop-readiness-ap";
  String GROUP_OWNER_SETTLEMENT = "alop-readiness-owner-settlement";

  TerminationReadinessReply checkReadiness(long tenantId);

  record TerminationReadinessReply(
      boolean ok,
      String service,
      long tenantId,
      boolean ready,
      List<String> blockers,
      String errorCode,
      String errorMessage) implements Serializable {

    public TerminationReadinessReply {
      blockers = blockers == null ? new ArrayList<>() : new ArrayList<>(blockers);
    }

    public static TerminationReadinessReply ready(String service, long tenantId) {
      return new TerminationReadinessReply(true, service, tenantId, true, new ArrayList<>(), null, null);
    }

    public static TerminationReadinessReply blocked(String service, long tenantId, List<String> blockers) {
      List<String> copy = blockers == null ? new ArrayList<>() : new ArrayList<>(blockers);
      return new TerminationReadinessReply(true, service, tenantId, copy.isEmpty(), copy, null, null);
    }

    public static TerminationReadinessReply failure(String service, long tenantId, String code, String message) {
      return new TerminationReadinessReply(false, service, tenantId, false, new ArrayList<>(), code, message);
    }
  }
}
