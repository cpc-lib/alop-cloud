package com.company.alop.iam.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;

/**
 * Anticorruption port for external mini-program OAuth code exchange (WeChat / Alipay).
 * Defaults to fail-closed {@link #unconfigured()} returning HTTP {@code 501 OAUTH_PROVIDER_NOT_CONFIGURED}.
 */
public interface MiniAppOAuthPort {

  ErrorDefinition OAUTH_PROVIDER_NOT_CONFIGURED = new ErrorDefinition(
      "OAUTH_PROVIDER_NOT_CONFIGURED",
      501,
      false,
      "External mini-program code exchange provider is not configured; use account and password login");
  ErrorDefinition OAUTH_CODE_INVALID = new ErrorDefinition(
      "OAUTH_CODE_INVALID",
      401,
      false,
      "External mini-program authorization code is invalid or expired");
  ErrorDefinition OAUTH_USER_NOT_BOUND = new ErrorDefinition(
      "OAUTH_USER_NOT_BOUND",
      404,
      false,
      "External mini-program identity is not bound to an active local user account");
  ErrorDefinition OAUTH_PROVIDER_UNAVAILABLE = new ErrorDefinition(
      "OAUTH_PROVIDER_UNAVAILABLE",
      503,
      true,
      "External mini-program OAuth provider is temporarily unavailable");

  record ExchangeRequest(
      String code,
      String encryptedData,
      String iv,
      String tenantCode) {
  }

  record VerifiedExternalIdentity(
      String provider,
      String appId,
      String openId,
      String unionId,
      Long boundUserId) {
  }

  String provider();

  VerifiedExternalIdentity exchangeCode(ExchangeRequest request);

  static MiniAppOAuthPort unconfigured() {
    return new MiniAppOAuthPort() {
      @Override
      public String provider() {
        return "NONE";
      }

      @Override
      public VerifiedExternalIdentity exchangeCode(ExchangeRequest request) {
        throw new BusinessException(OAUTH_PROVIDER_NOT_CONFIGURED);
      }
    };
  }
}
