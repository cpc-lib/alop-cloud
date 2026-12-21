package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.tenant.api.dto.TenantDirectoryItem;
import com.company.alop.tenant.application.port.TenantDirectoryRepository;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/** Lock-free batch point query for internal tenant directory metadata via MyBatis-Plus + XML. */
public class JdbcTenantDirectoryRepository implements TenantDirectoryRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public JdbcTenantDirectoryRepository(DataSource dataSource) {
    this(TenantMapperSupport.factoryFrom(dataSource));
  }

  public JdbcTenantDirectoryRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory =
        Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public List<TenantDirectoryItem> findByIds(List<Long> tenantIds) throws SQLException {
    if (tenantIds == null || tenantIds.isEmpty()) {
      return List.of();
    }
    List<Map<String, Object>> rows = TenantMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findTenantDirectoryByIds(tenantIds));
    List<TenantDirectoryItem> items = new ArrayList<>(rows.size());
    for (Map<String, Object> row : rows) {
      long tenantId = ((Number) TenantMapperSupport.col(row, "id")).longValue();
      Object statusValue = TenantMapperSupport.col(row, "status");
      String status = statusValue == null ? null : statusValue.toString();
      if (status == null || status.isBlank()) {
        throw new SQLException("Tenant status is null or blank for tenantId=" + tenantId);
      }
      items.add(new TenantDirectoryItem(
          tenantId,
          (String) TenantMapperSupport.col(row, "tenant_code"),
          (String) TenantMapperSupport.col(row, "tenant_name"),
          status
      ));
    }
    return List.copyOf(items);
  }
}
