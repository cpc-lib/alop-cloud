package com.company.alop.file.infrastructure.config;

import com.company.alop.file.application.service.ObjectStoragePresignPort;
import com.company.alop.file.application.service.VirusScanPort;
import com.company.alop.file.infrastructure.integration.HttpVirusScanAdapter;
import com.company.alop.file.infrastructure.integration.S3SigV4PresignAdapter;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Pluggable Spring wiring for S3/MinIO AWS SigV4 presigner and virus-scan adapters. */
@Configuration(proxyBeanMethods = false)
public class FileStorageProviderConfiguration {

  @Bean
  @ConditionalOnMissingBean(ObjectStoragePresignPort.class)
  ObjectStoragePresignPort objectStoragePresignPort(
      @Value("${alop.file.storage.endpoint:}") String endpoint,
      @Value("${alop.file.storage.region:us-east-1}") String region,
      @Value("${alop.file.storage.access-key:}") String accessKey,
      @Value("${alop.file.storage.secret-key:}") String secretKey) {
    S3SigV4PresignAdapter adapter = new S3SigV4PresignAdapter(endpoint, region, accessKey, secretKey, Clock.systemUTC());
    return adapter.isConfigured() ? adapter : ObjectStoragePresignPort.unconfigured();
  }

  @Bean
  @ConditionalOnMissingBean(VirusScanPort.class)
  VirusScanPort virusScanPort(
      @Value("${alop.file.virus-scan.endpoint:}") String endpoint,
      @Value("${alop.file.virus-scan.timeout:3s}") Duration timeout) {
    HttpVirusScanAdapter adapter = new HttpVirusScanAdapter(endpoint, timeout);
    return adapter.isConfigured() ? adapter : VirusScanPort.pendingOnly();
  }
}
