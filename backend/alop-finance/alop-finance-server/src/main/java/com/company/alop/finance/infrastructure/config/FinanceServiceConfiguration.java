package com.company.alop.finance.infrastructure.config;

import com.company.alop.finance.application.service.FinanceAllocationService;
import com.company.alop.finance.application.service.FinanceEnterpriseService;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class FinanceServiceConfiguration {

  @Bean
  SnowflakeIdGenerator financeIdGenerator(@Value("${alop.finance.worker-id:12}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  FinanceAllocationService financeAllocationService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new FinanceAllocationService(dataSource, ids::nextId, Clock.systemUTC());
  }

  @Bean
  FinanceEnterpriseService financeEnterpriseService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new FinanceEnterpriseService(dataSource, ids::nextId, Clock.systemUTC());
  }
}
