package com.company.alop.invoice.infrastructure.integration.nuonuo;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Computes Nuonuo Open Platform {@code X-Nuonuo-Sign} header for {@code /open/v1/services}:
 * <pre>
 * signString = "a=services&amp;l=v1&amp;p=open&amp;k={appKey}&amp;i={senid}&amp;n={nonce}&amp;t={timestamp}&amp;f={rawRequestBody}"
 * X-Nuonuo-Sign = Base64(HmacSHA1(appSecret, signString))
 * </pre>
 */
public final class NuonuoSignUtil {

  private NuonuoSignUtil() {}

  public static String buildSignString(
      String appKey, String senid, String nonce, String timestamp, String rawRequestBody) {
    Objects.requireNonNull(appKey, "appKey must not be null");
    Objects.requireNonNull(senid, "senid must not be null");
    Objects.requireNonNull(nonce, "nonce must not be null");
    Objects.requireNonNull(timestamp, "timestamp must not be null");
    String body = rawRequestBody == null ? "" : rawRequestBody;
    return "a=services&l=v1&p=open"
        + "&k=" + appKey
        + "&i=" + senid
        + "&n=" + nonce
        + "&t=" + timestamp
        + "&f=" + body;
  }

  public static String sign(
      String appKey, String appSecret, String senid, String nonce, String timestamp, String rawRequestBody) {
    if (appSecret == null || appSecret.isBlank()) {
      throw new IllegalArgumentException("appSecret must not be blank");
    }
    String signString = buildSignString(appKey, senid, nonce, timestamp, rawRequestBody);
    try {
      Mac mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
      byte[] digest = mac.doFinal(signString.getBytes(StandardCharsets.UTF_8));
      return Base64.getEncoder().encodeToString(digest);
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to compute X-Nuonuo-Sign", ex);
    }
  }
}
