package com.company.alop.iam.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.iam.application.service.ExternalIdentityBindingResolver;
import com.company.alop.iam.application.service.MiniAppOAuthPort;
import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MiniAppOAuthAdapterTest {

  private static final MiniAppOAuthPort.ExchangeRequest REQ =
      new MiniAppOAuthPort.ExchangeRequest("wx-code-123", null, null, "acme");

  @Test
  void unconfiguredPortFailsClosedWith501() {
    MiniAppOAuthPort port = MiniAppOAuthPort.unconfigured();
    assertEquals("NONE", port.provider());
    BusinessException ex = assertThrows(BusinessException.class, () -> port.exchangeCode(REQ));
    assertEquals(501, ex.error().httpStatus());
    assertEquals("OAUTH_PROVIDER_NOT_CONFIGURED", ex.error().code());
  }

  @Test
  void wechatAdapterRejectsMissingOrPlaceholderSecretsAndInsecureEndpoints() {
    WechatMiniAppOAuthAdapter placeholder = new WechatMiniAppOAuthAdapter(
        WechatMiniAppOAuthAdapter.DEFAULT_ENDPOINT, "CHANGE_ME", "secret", Duration.ofSeconds(2),
        ExternalIdentityBindingResolver.unbound(),
        (uri, t) -> new WechatMiniAppOAuthAdapter.RawResponse(200, "{\"openid\":\"oid\"}"));
    assertEquals("OAUTH_PROVIDER_NOT_CONFIGURED",
        assertThrows(BusinessException.class, () -> placeholder.exchangeCode(REQ)).error().code());

    WechatMiniAppOAuthAdapter insecure = new WechatMiniAppOAuthAdapter(
        "http://api.weixin.qq.com/sns/jscode2session", "wx-app", "real-secret", Duration.ofSeconds(2),
        ExternalIdentityBindingResolver.unbound(),
        (uri, t) -> new WechatMiniAppOAuthAdapter.RawResponse(200, "{\"openid\":\"oid\"}"));
    assertEquals("OAUTH_PROVIDER_NOT_CONFIGURED",
        assertThrows(BusinessException.class, () -> insecure.exchangeCode(REQ)).error().code());
  }

  @Test
  void wechatAdapterHandlesErrorsUnboundAndBoundIdentities() {
    WechatMiniAppOAuthAdapter invalidCode = new WechatMiniAppOAuthAdapter(
        WechatMiniAppOAuthAdapter.DEFAULT_ENDPOINT, "wx-app", "real-secret", Duration.ofSeconds(2),
        ExternalIdentityBindingResolver.unbound(),
        (uri, t) -> new WechatMiniAppOAuthAdapter.RawResponse(200, "{\"errcode\":40029,\"errmsg\":\"invalid code\"}"));
    assertEquals(401,
        assertThrows(BusinessException.class, () -> invalidCode.exchangeCode(REQ)).error().httpStatus());

    WechatMiniAppOAuthAdapter ioFail = new WechatMiniAppOAuthAdapter(
        WechatMiniAppOAuthAdapter.DEFAULT_ENDPOINT, "wx-app", "real-secret", Duration.ofSeconds(2),
        ExternalIdentityBindingResolver.unbound(),
        (uri, t) -> {
          throw new IOException("timeout");
        });
    assertEquals(503,
        assertThrows(BusinessException.class, () -> ioFail.exchangeCode(REQ)).error().httpStatus());

    WechatMiniAppOAuthAdapter unbound = new WechatMiniAppOAuthAdapter(
        WechatMiniAppOAuthAdapter.DEFAULT_ENDPOINT, "wx-app", "real-secret", Duration.ofSeconds(2),
        ExternalIdentityBindingResolver.unbound(),
        (uri, t) -> new WechatMiniAppOAuthAdapter.RawResponse(200, "{\"openid\":\"oid-1\",\"unionid\":\"uid-1\"}"));
    BusinessException unboundEx = assertThrows(BusinessException.class, () -> unbound.exchangeCode(REQ));
    assertEquals(404, unboundEx.error().httpStatus());
    assertEquals("OAUTH_USER_NOT_BOUND", unboundEx.error().code());

    WechatMiniAppOAuthAdapter bound = new WechatMiniAppOAuthAdapter(
        WechatMiniAppOAuthAdapter.DEFAULT_ENDPOINT, "wx-app", "real-secret", Duration.ofSeconds(2),
        (provider, appId, openId, unionId) ->
            "WECHAT".equals(provider) && "wx-app".equals(appId) && "oid-1".equals(openId)
                ? Optional.of(42L)
                : Optional.empty(),
        (uri, t) -> {
          assertTrue(uri.getQuery().contains("js_code=wx-code-123"));
          return new WechatMiniAppOAuthAdapter.RawResponse(200, "{\"openid\":\"oid-1\",\"unionid\":\"uid-1\"}");
        });
    MiniAppOAuthPort.VerifiedExternalIdentity verified = bound.exchangeCode(REQ);
    assertEquals("WECHAT", verified.provider());
    assertEquals("oid-1", verified.openId());
    assertEquals("uid-1", verified.unionId());
    assertEquals(42L, verified.boundUserId());
  }

  @Test
  void alipayAdapterSignsRequestsAndVerifiesRsa2ResponseSignatures() throws Exception {
    AlipayMiniAppOAuthAdapter uncfg = new AlipayMiniAppOAuthAdapter("CHANGE_ME", "k1", "p1");
    assertFalse(uncfg.hasRequiredConfig());
    assertEquals(501, assertThrows(BusinessException.class, () -> uncfg.exchangeCode(REQ)).error().httpStatus());

    var kpg = java.security.KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    var merchantKp = kpg.generateKeyPair();
    var alipayKp = kpg.generateKeyPair();
    String merchantPrivB64 = java.util.Base64.getEncoder().encodeToString(merchantKp.getPrivate().getEncoded());
    String alipayPubB64 = java.util.Base64.getEncoder().encodeToString(alipayKp.getPublic().getEncoded());

    String innerResp = "{\"code\":\"10000\",\"open_id\":\"ali-oid-7\",\"access_token\":\"tok\"}";
    String validSig = AlipayMiniAppOAuthAdapter.signRsa2(innerResp, alipayKp.getPrivate());
    String goodBody = "{\"alipay_system_oauth_token_response\":" + innerResp + ",\"sign\":\"" + validSig + "\"}";
    String tamperedBody = "{\"alipay_system_oauth_token_response\":{\"code\":\"10000\",\"open_id\":\"ali-evil\"},\"sign\":\"" + validSig + "\"}";

    var tamperedAdapter = new AlipayMiniAppOAuthAdapter(
        AlipayMiniAppOAuthAdapter.DEFAULT_GATEWAY, "20210001", merchantPrivB64, alipayPubB64,
        Duration.ofSeconds(2), java.time.Clock.systemUTC(),
        (p, a, o, u) -> Optional.of(99L),
        (uri, body, t) -> new AlipayMiniAppOAuthAdapter.RawResponse(200, tamperedBody));
    assertEquals(401, assertThrows(BusinessException.class, () -> tamperedAdapter.exchangeCode(REQ)).error().httpStatus());

    var boundAdapter = new AlipayMiniAppOAuthAdapter(
        AlipayMiniAppOAuthAdapter.DEFAULT_GATEWAY, "20210001", merchantPrivB64, alipayPubB64,
        Duration.ofSeconds(2), java.time.Clock.systemUTC(),
        (p, a, o, u) -> "ALIPAY".equals(p) && "ali-oid-7".equals(o) ? Optional.of(88L) : Optional.empty(),
        (uri, body, t) -> {
          assertTrue(body.contains("sign_type=RSA2"));
          assertTrue(body.contains("method=alipay.system.oauth.token"));
          return new AlipayMiniAppOAuthAdapter.RawResponse(200, goodBody);
        });
    assertTrue(boundAdapter.hasRequiredConfig());
    var verified = boundAdapter.exchangeCode(REQ);
    assertEquals("ALIPAY", verified.provider());
    assertEquals("ali-oid-7", verified.openId());
    assertEquals(88L, verified.boundUserId());
  }
}
