package cc.ivera.alop.framework.mybatis;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusPropertiesCustomizer;
import com.baomidou.mybatisplus.autoconfigure.SqlSessionFactoryBeanCustomizer;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * Shared MyBatis-Plus + XML auto-configuration for ALOP Cloud microservices.
 * Standardizes XML mapper discovery ({@code classpath*:mapper/**}{@code /*.xml}),
 * underscore-to-camelCase mapping, optimistic locking ({@code @Version}), and
 * {@link AlopTransactionFactory} so explicit {@code openSession(false)} calls
 * always run inside a real ACID local transaction even outside {@code @Transactional}.
 */
@AutoConfiguration(beforeName = "com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration")
@ConditionalOnClass({MybatisPlusInterceptor.class, MybatisPlusPropertiesCustomizer.class})
public class AlopMybatisPlusAutoConfiguration {

  public static final String DEFAULT_MAPPER_LOCATIONS = "classpath*:mapper/**/*.xml";

  @Bean
  @ConditionalOnMissingBean(MybatisPlusInterceptor.class)
  public MybatisPlusInterceptor mybatisPlusInterceptor() {
    MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
    interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
    return interceptor;
  }

  @Bean
  public MybatisPlusPropertiesCustomizer alopMybatisPlusPropertiesCustomizer() {
    return properties -> {
      if (properties.getMapperLocations() == null || properties.getMapperLocations().length == 0) {
        properties.setMapperLocations(new String[] {DEFAULT_MAPPER_LOCATIONS});
      }
      if (properties.getConfiguration() != null) {
        properties.getConfiguration().setMapUnderscoreToCamelCase(true);
      }
    };
  }

  @Bean
  public SqlSessionFactoryBeanCustomizer alopTransactionFactoryCustomizer() {
    return factoryBean -> factoryBean.setTransactionFactory(new AlopTransactionFactory());
  }
}
