package com.company.alop.ownersettlement.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.ownersettlement.application.service.OwnerSettlementService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.ownersettlement.infrastructure.persistence.mapper")
public class OwnerSettlementServiceConfiguration {

  @Bean
  OwnerSettlementService ownerSettlementService(
      SqlSessionFactory sqlSessionFactory, @Value("${alop.owner-settlement.worker-id:31}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new OwnerSettlementService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }
}
