package com.company.alop.integration.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.integration.application.service.IntegrationTaskService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.integration.infrastructure.persistence.mapper")
public class IntegrationServiceConfiguration {

  @Bean
  SnowflakeIdGenerator integrationIdGenerator(
      @Value("${alop.integration.worker-id:25}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  IntegrationTaskService integrationTaskService(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new IntegrationTaskService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }
}
