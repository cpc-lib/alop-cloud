package com.company.alop.infra.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.infra.application.service.SystemInfraService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.infra.infrastructure.persistence.mapper")
public class InfraServiceConfiguration {

  @Bean
  SnowflakeIdGenerator infraIdGenerator(@Value("${alop.infra.worker-id:24}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  SystemInfraService systemInfraService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      @Value("${spring.application.name:alop-infra}") String serviceName,
      @Value("${spring.profiles.active:default}") String activeProfile) {
    return new SystemInfraService(sqlSessionFactory, ids::nextId, Clock.systemUTC(), serviceName, activeProfile);
  }
}
