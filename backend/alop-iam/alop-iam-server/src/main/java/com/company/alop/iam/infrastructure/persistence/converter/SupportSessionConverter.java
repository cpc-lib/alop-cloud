package com.company.alop.iam.infrastructure.persistence.converter;

import com.company.alop.iam.api.enums.SupportSessionStatus;
import com.company.alop.iam.application.service.SupportSessionStore;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import com.company.alop.iam.domain.supportsession.SupportSession;
import java.util.Objects;

/** Converts between {@link SupportSessionStore.StoredSupportSession} and domain {@link SupportSession}. */
public final class SupportSessionConverter {

  private SupportSessionConverter() {
  }

  public static SupportSession toDomain(SupportSessionStore.StoredSupportSession stored) {
    Objects.requireNonNull(stored, "stored must not be null");
    return new SupportSession(
        stored.sessionId(),
        UserId.of(stored.staffUserId()),
        TenantId.of(stored.tenantId()),
        stored.reason(),
        stored.scope(),
        SupportSessionStatus.fromCode(stored.status()),
        stored.createdAt(),
        stored.expiresAt(),
        null);
  }

  public static SupportSessionStore.StoredSupportSession toStored(SupportSession session) {
    Objects.requireNonNull(session, "session must not be null");
    return new SupportSessionStore.StoredSupportSession(
        session.sessionId(),
        session.targetTenantId().value(),
        session.staffUserId().value(),
        session.status().name(),
        session.reason(),
        session.scope(),
        session.expiresAt(),
        session.createdAt());
  }
}
