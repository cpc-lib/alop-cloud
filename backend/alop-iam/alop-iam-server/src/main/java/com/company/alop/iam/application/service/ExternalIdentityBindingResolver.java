package com.company.alop.iam.application.service;

import java.util.Optional;

/**
 * Resolves a cryptographically verified external OAuth identity ({@code openId}/{@code unionId})
 * to a pre-bound local {@code platform_user.id}. Defaults to {@link #unbound()} (fail-closed).
 */
@FunctionalInterface
public interface ExternalIdentityBindingResolver {

  Optional<Long> findBoundUserId(String provider, String appId, String openId, String unionId);

  static ExternalIdentityBindingResolver unbound() {
    return (provider, appId, openId, unionId) -> Optional.empty();
  }
}
