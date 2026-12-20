package com.company.alop.iam.application.service;

import com.company.alop.framework.common.error.ErrorDefinition;

/**
 * Anticorruption port for login captcha / human-verification checks (ISSUE-018).
 * Implementations must fail closed when verification fails or the provider is unavailable.
 */
public interface CaptchaVerificationPort {

  ErrorDefinition CAPTCHA_REQUIRED =
      new ErrorDefinition("CAPTCHA_REQUIRED", 400, false, "请先完成验证码校验");
  ErrorDefinition CAPTCHA_INVALID =
      new ErrorDefinition("CAPTCHA_INVALID", 403, false, "验证码无效或已过期");
  ErrorDefinition CAPTCHA_UNAVAILABLE =
      new ErrorDefinition("CAPTCHA_UNAVAILABLE", 503, true, "验证码服务暂不可用");

  void verifyOrThrow(String captchaToken);
}
