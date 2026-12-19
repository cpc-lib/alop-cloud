package com.company.alop.crm.infrastructure.config;

import com.company.alop.crm.application.service.CrmCustomerService;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.datascope.DataScopeTargetResolver;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class CrmServiceConfiguration {

  @Bean
  CrmCustomerService crmCustomerService(
      DataSource dataSource,
      ObjectProvider<DataScopeTargetResolver> targetResolverProvider,
      @Value("${alop.crm.worker-id:19}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new CrmCustomerService(dataSource, ids::nextId, Clock.systemUTC(), targetResolverProvider.getIfAvailable());
  }
}
