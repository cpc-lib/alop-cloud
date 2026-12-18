package com.company.alop.notification.infrastructure.config;

import com.company.alop.notification.application.service.NotificationDispatchService;
import com.company.alop.notification.application.service.NotificationManagementService;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class NotificationServiceConfiguration {

  @Bean
  NotificationDispatchService notificationDispatchService(DataSource dataSource) {
    return new NotificationDispatchService(dataSource, new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet, Clock.systemUTC());
  }

  @Bean
  NotificationManagementService notificationManagementService(DataSource dataSource) {
    return new NotificationManagementService(dataSource);
  }
}
