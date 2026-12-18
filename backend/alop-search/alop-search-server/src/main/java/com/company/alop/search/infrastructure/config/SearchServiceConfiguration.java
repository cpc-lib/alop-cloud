package com.company.alop.search.infrastructure.config;

import com.company.alop.search.application.service.TenantSearchIndexService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class SearchServiceConfiguration {

  @Bean
  TenantSearchIndexService tenantSearchIndexService() {
    return new TenantSearchIndexService();
  }
}
