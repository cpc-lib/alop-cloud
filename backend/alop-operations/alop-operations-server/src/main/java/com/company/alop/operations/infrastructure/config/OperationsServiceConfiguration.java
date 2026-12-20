package com.company.alop.operations.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.operations.application.service.OperationsWorkOrderService;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.operations.infrastructure.persistence.mapper")
public class OperationsServiceConfiguration {

  @Bean
  OperationsWorkOrderService operationsWorkOrderService(
      SqlSessionFactory sqlSessionFactory, @Value("${alop.operations.worker-id:29}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new OperationsWorkOrderService(sqlSessionFactory, ids::nextId);
  }
}
