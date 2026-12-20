package com.company.alop.notification.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.notification.application.service.NotificationDispatchService;
import com.company.alop.notification.application.service.NotificationManagementService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.notification.infrastructure.persistence.mapper")
public class NotificationServiceConfiguration {

  @Bean
  SnowflakeIdGenerator notificationIdGenerator(
      @Value("${alop.notification.worker-id:28}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  NotificationDispatchService notificationDispatchService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new NotificationDispatchService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  NotificationManagementService notificationManagementService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new NotificationManagementService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }
}
