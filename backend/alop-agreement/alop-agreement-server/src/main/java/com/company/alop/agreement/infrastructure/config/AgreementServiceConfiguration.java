package com.company.alop.agreement.infrastructure.config;

import com.company.alop.agreement.application.service.AgreementExtensionsService;
import com.company.alop.agreement.application.service.AgreementLifecycleService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AgreementServiceConfiguration {

  @Bean
  AgreementLifecycleService agreementLifecycleService(DataSource dataSource) {
    return new AgreementLifecycleService(dataSource);
  }

  @Bean
  AgreementExtensionsService agreementExtensionsService(DataSource dataSource) {
    return new AgreementExtensionsService(dataSource);
  }
}
