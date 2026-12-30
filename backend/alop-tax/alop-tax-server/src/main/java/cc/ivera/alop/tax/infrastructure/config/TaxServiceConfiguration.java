package cc.ivera.alop.tax.infrastructure.config;

import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.tax.application.service.SaleTaxBundleService;
import cc.ivera.alop.tax.application.service.TaxRuleService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.tax.infrastructure.persistence.mapper")
public class TaxServiceConfiguration {

  @Bean
  SnowflakeIdGenerator taxIdGenerator(@Value("${alop.tax.worker-id:34}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  TaxRuleService taxRuleService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator taxIdGenerator) {
    return new TaxRuleService(
        sqlSessionFactory, taxIdGenerator::nextId, Clock.systemUTC(), new JdbcAuditLogWriter(taxIdGenerator::nextId));
  }

  @Bean
  SaleTaxBundleService saleTaxBundleService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator taxIdGenerator) {
    return new SaleTaxBundleService(sqlSessionFactory, taxIdGenerator::nextId, Clock.systemUTC());
  }
}
