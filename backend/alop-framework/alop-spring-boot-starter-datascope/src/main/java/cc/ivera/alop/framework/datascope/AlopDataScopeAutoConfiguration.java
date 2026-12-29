package cc.ivera.alop.framework.datascope;

import cc.ivera.alop.organization.api.rpc.OrganizationDataScopeRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Auto-configuration registering {@link PermissionDataScopeInterceptor} for all Spring MVC handlers,
 * with dual-mode Dubbo 3 Triple ({@code alop.rpc.enabled=true}) or internal HTTP fallback resolution
 * against {@code alop-organization}.
 */
@AutoConfiguration
@ConditionalOnClass(WebMvcConfigurer.class)
public class AlopDataScopeAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean(PermissionDataScopeInterceptor.class)
  PermissionDataScopeInterceptor permissionDataScopeInterceptor() {
    return new PermissionDataScopeInterceptor();
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(DubboReference.class)
  @ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
  static class DubboDataScopeTargetResolverConfiguration {

    @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 1500, check = false)
    private OrganizationDataScopeRpcService organizationDataScopeRpcService;

    @Bean
    @ConditionalOnMissingBean(DataScopeTargetResolver.class)
    DataScopeTargetResolver dubboDataScopeTargetResolver() {
      return new DubboOrganizationDataScopeResolver(organizationDataScopeRpcService);
    }
  }

  @Bean
  @ConditionalOnMissingBean(DataScopeTargetResolver.class)
  DataScopeTargetResolver dataScopeTargetResolver(
      @Value("${alop.organization.base-url:}") String organizationBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    return new HttpOrganizationDataScopeResolver(organizationBaseUrl, internalAuthToken);
  }

  @Bean
  WebMvcConfigurer alopDataScopeWebMvcConfigurer(PermissionDataScopeInterceptor interceptor) {
    return new WebMvcConfigurer() {
      @Override
      public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/api/admin/**");
      }
    };
  }
}
