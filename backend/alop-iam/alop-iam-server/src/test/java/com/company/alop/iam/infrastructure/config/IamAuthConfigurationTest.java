package com.company.alop.iam.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.iam.application.service.KeyEncryptionPort;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.core.type.AnnotationMetadata;

class IamAuthConfigurationTest {

  @Test
  void rejectsInsecureOrMalformedTenantDirectoryUrls() {
    assertThrows(IllegalArgumentException.class,
        () -> IamAuthConfiguration.validateHttpsBaseUrl("http://tenant.internal:48100"));
    assertThrows(IllegalArgumentException.class,
        () -> IamAuthConfiguration.validateHttpsBaseUrl("https://user:pass@tenant.internal:48100"));
    assertThrows(IllegalArgumentException.class,
        () -> IamAuthConfiguration.validateHttpsBaseUrl("https://tenant.internal:48100/subpath"));
    assertThrows(IllegalArgumentException.class,
        () -> IamAuthConfiguration.validateHttpsBaseUrl("https://tenant.internal:48100?x=1"));
    assertEquals("https://tenant.internal:48100",
        IamAuthConfiguration.validateHttpsBaseUrl("https://tenant.internal:48100").toString());
  }

  @Test
  void selectsLocalAndKmsProvidersAndFailsFastOnInvalidKmsConfig() {
    IamAuthConfiguration config = new IamAuthConfiguration();
    byte[] rawKey = new byte[32];
    new SecureRandom().nextBytes(rawKey);
    String b64Key = Base64.getEncoder().encodeToString(rawKey);

    KeyEncryptionPort local = config.keyEncryptionPort("local", b64Key, "", "", "", Duration.ofSeconds(2));
    assertEquals("local-aes-gcm", local.providerId());

    KeyEncryptionPort kms = config.keyEncryptionPort(
        "kms", "", "https://kms.example.internal", "key-prod-1", "token-xyz", Duration.ofSeconds(2));
    assertEquals("http-kms-envelope", kms.providerId());

    assertThrows(IllegalStateException.class, () -> config.keyEncryptionPort(
        "kms", "", "http://kms.example.internal", "key-prod-1", "token-xyz", Duration.ofSeconds(2)));
    assertThrows(IllegalStateException.class, () -> config.keyEncryptionPort(
        "kms", "", "CHANGE_ME_HTTPS_KMS_URL", "key-prod-1", "token-xyz", Duration.ofSeconds(2)));
    assertThrows(IllegalArgumentException.class, () -> config.keyEncryptionPort(
        "hsm-unknown", b64Key, "", "", "", Duration.ofSeconds(2)));
  }

  @Test
  void conditionMatchesLocalKeyOrKmsProviderWithoutRequiringBoth() {
    IamAuthConfiguration.AnyKeyEncryptionConfiguredCondition condition =
        new IamAuthConfiguration.AnyKeyEncryptionConfiguredCondition();
    AnnotationMetadata metadata = AnnotationMetadata.introspect(IamAuthConfiguration.class);

    assertFalse(condition.matches(contextWith(new MockEnvironment()), metadata));
    assertTrue(condition.matches(contextWith(
        new MockEnvironment().withProperty("alop.security.auth.key-encryption-key", "abc")), metadata));
    assertTrue(condition.matches(contextWith(
        new MockEnvironment().withProperty("alop.security.auth.key-encryption-provider", "kms")), metadata));
  }

  private static ConditionContext contextWith(MockEnvironment env) {
    DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
    DefaultResourceLoader loader = new DefaultResourceLoader();
    return new ConditionContext() {
      @Override
      public org.springframework.beans.factory.support.BeanDefinitionRegistry getRegistry() {
        return beanFactory;
      }

      @Override
      public org.springframework.beans.factory.config.ConfigurableListableBeanFactory getBeanFactory() {
        return beanFactory;
      }

      @Override
      public org.springframework.core.env.Environment getEnvironment() {
        return env;
      }

      @Override
      public org.springframework.core.io.ResourceLoader getResourceLoader() {
        return loader;
      }

      @Override
      public ClassLoader getClassLoader() {
        return loader.getClassLoader();
      }
    };
  }
}
