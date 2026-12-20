package com.company.alop.framework.mybatis;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

/**
 * Helper to build a standalone MyBatis-Plus {@link SqlSessionFactory} backed by XML mappers,
 * supporting both Spring-free unit tests and caller-owned {@link java.sql.Connection} transactions.
 */
public final class MybatisSqlSessionFactoryHelper {

  private MybatisSqlSessionFactoryHelper() {
  }

  public static SqlSessionFactory build(
      DataSource dataSource, List<Class<?>> mapperInterfaces, List<String> xmlResourcePaths) {
    Objects.requireNonNull(dataSource, "dataSource must not be null");
    MybatisConfiguration configuration = new MybatisConfiguration();
    configuration.setMapUnderscoreToCamelCase(true);
    configuration.setEnvironment(new Environment("alop", new JdbcTransactionFactory(), dataSource));

    MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
    interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
    configuration.addInterceptor(interceptor);

    if (xmlResourcePaths != null) {
      ClassLoader cl = MybatisSqlSessionFactoryHelper.class.getClassLoader();
      for (String resourcePath : xmlResourcePaths) {
        try (InputStream in = cl.getResourceAsStream(resourcePath)) {
          if (in == null) {
            throw new IllegalStateException("MyBatis XML mapper resource not found: " + resourcePath);
          }
          XMLMapperBuilder builder = new XMLMapperBuilder(
              in, configuration, resourcePath, configuration.getSqlFragments());
          builder.parse();
        } catch (IOException ex) {
          throw new IllegalStateException("Failed to load MyBatis XML mapper: " + resourcePath, ex);
        }
      }
    }
    if (mapperInterfaces != null) {
      for (Class<?> mapper : mapperInterfaces) {
        if (!configuration.hasMapper(mapper)) {
          configuration.addMapper(mapper);
        }
      }
    }
    return new MybatisSqlSessionFactoryBuilder().build(configuration);
  }
}
