package com.company.alop.notification.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.notification.application.service.NotificationDispatchService;
import com.company.alop.notification.application.service.NotificationManagementService;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class NotificationServiceConfiguration {

  @Bean
  SnowflakeIdGenerator notificationIdGenerator(
      @Value("${alop.notification.worker-id:28}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  NotificationDispatchService notificationDispatchService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new NotificationDispatchService(dataSource, ids::nextId, Clock.systemUTC());
  }

  @Bean
  NotificationManagementService notificationManagementService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new NotificationManagementService(dataSource, ids::nextId, Clock.systemUTC());
  }
}
