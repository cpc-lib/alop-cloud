package com.company.alop.finance.infrastructure.config;

import com.company.alop.finance.application.service.FinanceAllocationService;
import com.company.alop.finance.application.service.FinanceEnterpriseService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class FinanceServiceConfiguration {

  @Bean
  FinanceAllocationService financeAllocationService(DataSource dataSource) {
    return new FinanceAllocationService(dataSource);
  }

  @Bean
  FinanceEnterpriseService financeEnterpriseService(DataSource dataSource) {
    return new FinanceEnterpriseService(dataSource);
  }
}
