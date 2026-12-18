package com.company.alop.organization.infrastructure.config;

import com.company.alop.organization.application.service.OrganizationDataScopeService;
import com.company.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OrganizationServiceConfiguration {

  @Bean
  JdbcOrganizationRepository jdbcOrganizationRepository(DataSource dataSource) {
    return new JdbcOrganizationRepository(dataSource);
  }

  @Bean
  OrganizationDataScopeService organizationDataScopeService(JdbcOrganizationRepository repository) {
    return new OrganizationDataScopeService(repository);
  }
}
