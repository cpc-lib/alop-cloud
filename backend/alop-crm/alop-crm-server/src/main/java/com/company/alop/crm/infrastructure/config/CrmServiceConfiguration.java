package com.company.alop.crm.infrastructure.config;

import com.company.alop.crm.application.service.CrmCustomerService;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.datascope.DataScopeTargetResolver;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.crm.infrastructure.persistence.mapper")
public class CrmServiceConfiguration {

  @Bean
  SnowflakeIdGenerator crmIdGenerator(@Value("${alop.crm.worker-id:19}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  CrmCustomerService crmCustomerService(
      SqlSessionFactory sqlSessionFactory,
      ObjectProvider<DataScopeTargetResolver> targetResolverProvider,
      SnowflakeIdGenerator ids) {
    return new CrmCustomerService(sqlSessionFactory, ids::nextId, Clock.systemUTC(), targetResolverProvider.getIfAvailable());
  }
}
