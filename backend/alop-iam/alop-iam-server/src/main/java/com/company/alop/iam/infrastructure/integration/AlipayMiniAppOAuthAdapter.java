package com.company.alop.iam.infrastructure.integration;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.iam.application.service.MiniAppOAuthPort;

/**
 * Fail-closed placeholder template for Alipay Mini Program RSA2 ({@code alipay.system.oauth.token}).
 * Never performs unsigned HTTP calls or fabricates identities; supply a custom {@link MiniAppOAuthPort}
 * bean backed by the verified Alipay SDK and KMS/Secret credentials in production.
 */
public final class AlipayMiniAppOAuthAdapter implements MiniAppOAuthPort {

  private final String appId;
  private final String privateKeyRef;
  private final String alipayPublicKeyRef;

  public AlipayMiniAppOAuthAdapter(String appId, String privateKeyRef, String alipayPublicKeyRef) {
    this.appId = appId == null ? "" : appId.trim();
    this.privateKeyRef = privateKeyRef == null ? "" : privateKeyRef.trim();
    this.alipayPublicKeyRef = alipayPublicKeyRef == null ? "" : alipayPublicKeyRef.trim();
  }

  public boolean hasRequiredConfig() {
    return isConfigured(appId) && isConfigured(privateKeyRef) && isConfigured(alipayPublicKeyRef);
  }

  @Override
  public String provider() {
    return "ALIPAY";
  }

  @Override
  public VerifiedExternalIdentity exchangeCode(ExchangeRequest request) {
    // Always fail closed until a real RSA2-signed Alipay SDK bean overrides MiniAppOAuthPort.
    throw new BusinessException(OAUTH_PROVIDER_NOT_CONFIGURED);
  }

  private static boolean isConfigured(String val) {
    return val != null && !val.isBlank() && !val.startsWith("CHANGE_ME");
  }
}
