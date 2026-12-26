package cc.ivera.alop.file.infrastructure.config;

import cc.ivera.alop.file.application.service.FileStorageService;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.file.infrastructure.persistence.mapper")
public class FileServiceConfiguration {

  @Bean
  SnowflakeIdGenerator fileIdGenerator(@Value("${alop.file.worker-id:21}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  FileStorageService fileStorageService(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new FileStorageService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }
}
