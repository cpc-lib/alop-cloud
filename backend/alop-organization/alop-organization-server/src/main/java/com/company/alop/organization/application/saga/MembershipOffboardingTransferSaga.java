package com.company.alop.organization.application.saga;

import com.company.alop.organization.api.enums.OwnershipBusinessType;
import com.company.alop.organization.application.command.OrganizationCommandHandler;
import com.company.alop.organization.application.command.TransferOwnershipCommand;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates the V7.0 SPEC closure condition for disabled memberships:
 * a disabled member must have pending ownership transferred or an explicit transfer task created.
 * Execution is idempotent by {@code idempotencyKey}.
 */
public class MembershipOffboardingTransferSaga {

  public enum SagaStatus {
    COMPLETED,
    PENDING_TRANSFER_TASK
  }

  public record PendingOwnershipItem(OwnershipBusinessType businessType, long businessId) {
    public PendingOwnershipItem {
      Objects.requireNonNull(businessType, "businessType must not be null");
      if (businessId <= 0) {
        throw new OrganizationDomainException(
            OrganizationErrorCode.OWNERSHIP_TRANSFER_INVALID, "businessId must be positive");
      }
    }
  }

  public record SagaResult(
      String idempotencyKey,
      long tenantId,
      long disabledMembershipId,
      SagaStatus status,
      int transferredCount,
      boolean replayed) {
  }

  private final OrganizationCommandHandler commandHandler;
  private final Map<String, SagaResult> processedResults = new ConcurrentHashMap<>();

  public MembershipOffboardingTransferSaga(OrganizationCommandHandler commandHandler) {
    this.commandHandler = Objects.requireNonNull(commandHandler, "commandHandler must not be null");
  }

  public SagaResult execute(
      String idempotencyKey,
      long tenantId,
      long disabledMembershipId,
      Long replacementOwnerId,
      List<PendingOwnershipItem> pendingItems,
      long operatorMembershipId,
      Instant occurredAt) {
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT, "idempotencyKey must not be blank");
    }
    if (tenantId <= 0 || disabledMembershipId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN,
          "tenantId and disabledMembershipId must be positive");
    }
    SagaResult existing = processedResults.get(idempotencyKey);
    if (existing != null) {
      if (existing.tenantId() != tenantId) {
        throw new OrganizationDomainException(OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN);
      }
      return new SagaResult(
          existing.idempotencyKey(),
          existing.tenantId(),
          existing.disabledMembershipId(),
          existing.status(),
          existing.transferredCount(),
          true);
    }

    List<PendingOwnershipItem> items = pendingItems == null ? List.of() : pendingItems;
    if (items.isEmpty()) {
      SagaResult done = new SagaResult(
          idempotencyKey, tenantId, disabledMembershipId, SagaStatus.COMPLETED, 0, false);
      processedResults.put(idempotencyKey, done);
      return done;
    }

    if (replacementOwnerId == null || replacementOwnerId <= 0 || replacementOwnerId.equals(disabledMembershipId)) {
      SagaResult pending = new SagaResult(
          idempotencyKey, tenantId, disabledMembershipId, SagaStatus.PENDING_TRANSFER_TASK, 0, false);
      processedResults.put(idempotencyKey, pending);
      return pending;
    }

    int count = 0;
    for (PendingOwnershipItem item : items) {
      commandHandler.handle(new TransferOwnershipCommand(
          tenantId,
          item.businessType(),
          item.businessId(),
          disabledMembershipId,
          replacementOwnerId,
          "membership_disabled_offboarding",
          operatorMembershipId,
          occurredAt,
          null));
      count++;
    }
    SagaResult done = new SagaResult(
        idempotencyKey, tenantId, disabledMembershipId, SagaStatus.COMPLETED, count, false);
    processedResults.put(idempotencyKey, done);
    return done;
  }
}
