package cc.ivera.alop.notification.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.notification.application.service.NotificationDispatchService;
import cc.ivera.alop.notification.application.service.NotificationManagementService;
import java.time.Clock;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.notification.infrastructure.persistence.mapper")
public class NotificationServiceConfiguration {

  @Bean
  SnowflakeIdGenerator notificationIdGenerator(
      @Value("${alop.notification.worker-id:28}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  NotificationDispatchService notificationDispatchService(
      DataSource dataSource, SnowflakeIdGenerator ids) {
    return new NotificationDispatchService(dataSource, ids::nextId, Clock.systemUTC());
  }

  @Bean
  NotificationManagementService notificationManagementService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new NotificationManagementService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }
}
