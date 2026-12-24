package com.company.alop.iam.domain.auth;

import com.company.alop.iam.domain.model.MembershipId;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import java.util.Objects;

/** Binding between an external OAuth provider subject (e.g., WeChat/Alipay openid) and a tenant membership. */
public record ExternalIdentityBinding(
    String provider,
    String externalSubject,
    UserId userId,
    TenantId tenantId,
    MembershipId membershipId,
    boolean active) {

  public ExternalIdentityBinding {
    if (provider == null || provider.isBlank()) {
      throw new IllegalArgumentException("provider is required");
    }
    if (externalSubject == null || externalSubject.isBlank()) {
      throw new IllegalArgumentException("externalSubject is required");
    }
    Objects.requireNonNull(userId, "userId must not be null");
    Objects.requireNonNull(tenantId, "tenantId must not be null");
    Objects.requireNonNull(membershipId, "membershipId must not be null");
    provider = provider.trim().toUpperCase();
    externalSubject = externalSubject.trim();
  }
}
