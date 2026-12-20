package com.company.alop.organization.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.organization.application.service.OrganizationDataScopeService;
import com.company.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.organization.infrastructure.persistence.mapper")
public class OrganizationServiceConfiguration {

  @Bean
  SnowflakeIdGenerator organizationIdGenerator(
      @Value("${alop.organization.worker-id:30}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcOrganizationRepository jdbcOrganizationRepository(SqlSessionFactory sqlSessionFactory) {
    return new JdbcOrganizationRepository(sqlSessionFactory);
  }

  @Bean
  OrganizationDataScopeService organizationDataScopeService(
      JdbcOrganizationRepository repository, SnowflakeIdGenerator ids) {
    return new OrganizationDataScopeService(repository, ids::nextId);
  }
}
