package com.company.alop.workflow.infrastructure.config;

import com.company.alop.workflow.application.service.WorkflowApprovalService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class WorkflowServiceConfiguration {

  @Bean
  WorkflowApprovalService workflowApprovalService(DataSource dataSource) {
    return new WorkflowApprovalService(dataSource);
  }
}
