package com.company.alop.framework.datascope;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Auto-configuration registering {@link PermissionDataScopeInterceptor} for all Spring MVC handlers.
 */
@AutoConfiguration
@ConditionalOnClass(WebMvcConfigurer.class)
public class AlopDataScopeAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean(PermissionDataScopeInterceptor.class)
  PermissionDataScopeInterceptor permissionDataScopeInterceptor() {
    return new PermissionDataScopeInterceptor();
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
