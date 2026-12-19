package com.company.alop.workflow.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.workflow.application.service.WorkflowApprovalService;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class WorkflowServiceConfiguration {

  @Bean
  SnowflakeIdGenerator workflowIdGenerator(@Value("${alop.workflow.worker-id:35}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  WorkflowApprovalService workflowApprovalService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new WorkflowApprovalService(dataSource, ids::nextId, Clock.systemUTC());
  }
}
