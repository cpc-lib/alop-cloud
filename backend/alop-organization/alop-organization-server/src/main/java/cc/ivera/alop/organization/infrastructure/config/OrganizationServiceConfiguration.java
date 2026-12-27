package cc.ivera.alop.organization.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.organization.application.service.MembershipDepartmentService;
import cc.ivera.alop.organization.application.service.OrganizationDataScopeService;
import cc.ivera.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.organization.infrastructure.persistence.mapper")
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
  MembershipDepartmentService membershipDepartmentService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new MembershipDepartmentService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  OrganizationDataScopeService organizationDataScopeService(
      JdbcOrganizationRepository repository,
      SnowflakeIdGenerator ids,
      MembershipDepartmentService membershipDepartmentService) {
    return new OrganizationDataScopeService(repository, ids::nextId, membershipDepartmentService);
  }
}
