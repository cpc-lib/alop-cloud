package com.company.alop.iam.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.util.Locale;

/**
 * Enforces baseline IAM password complexity rules when provisioning or updating local credentials.
 */
public final class PasswordPolicy {

  public static final int MIN_LENGTH = 10;
  public static final int MAX_LENGTH = 256;
  public static final int MIN_CATEGORIES = 3;

  public static final ErrorDefinition WEAK_PASSWORD = new ErrorDefinition(
      "WEAK_PASSWORD", 400, false,
      "密码须为 10-256 位、不含空白与用户名，且至少包含大写字母、小写字母、数字、特殊字符中的三类");

  private PasswordPolicy() {
  }

  public static void validate(String username, String password) {
    if (password == null || password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
      throw new BusinessException(WEAK_PASSWORD);
    }
    boolean hasUpper = false;
    boolean hasLower = false;
    boolean hasDigit = false;
    boolean hasSymbol = false;
    for (int i = 0; i < password.length(); i++) {
      char ch = password.charAt(i);
      if (Character.isWhitespace(ch)) {
        throw new BusinessException(WEAK_PASSWORD);
      }
      if (ch >= 'A' && ch <= 'Z') {
        hasUpper = true;
      } else if (ch >= 'a' && ch <= 'z') {
        hasLower = true;
      } else if (ch >= '0' && ch <= '9') {
        hasDigit = true;
      } else {
        hasSymbol = true;
      }
    }
    int categories = (hasUpper ? 1 : 0) + (hasLower ? 1 : 0) + (hasDigit ? 1 : 0) + (hasSymbol ? 1 : 0);
    if (categories < MIN_CATEGORIES) {
      throw new BusinessException(WEAK_PASSWORD);
    }
    if (username != null) {
      String normUser = username.trim().toLowerCase(Locale.ROOT);
      if (normUser.length() >= 3 && password.toLowerCase(Locale.ROOT).contains(normUser)) {
        throw new BusinessException(WEAK_PASSWORD);
      }
    }
  }
}
