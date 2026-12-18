package com.company.alop.crm.infrastructure.config;

import com.company.alop.crm.application.service.CrmCustomerService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class CrmServiceConfiguration {

  @Bean
  CrmCustomerService crmCustomerService(DataSource dataSource) {
    return new CrmCustomerService(dataSource);
  }
}
