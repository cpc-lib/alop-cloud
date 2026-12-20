package com.company.alop.workflow.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.workflow.application.service.WorkflowApprovalService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.workflow.infrastructure.persistence.mapper")
public class WorkflowServiceConfiguration {

  @Bean
  SnowflakeIdGenerator workflowIdGenerator(@Value("${alop.workflow.worker-id:35}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  WorkflowApprovalService workflowApprovalService(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new WorkflowApprovalService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }
}
