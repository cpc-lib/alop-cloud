package cc.ivera.alop.tenant.infrastructure.persistence.repository;

import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import cc.ivera.alop.tenant.application.port.TenantDirectoryRepository;
import cc.ivera.alop.tenant.infrastructure.persistence.entity.TenantRowEntity;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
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
    List<TenantRowEntity> rows = TenantMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findTenantDirectoryByIds(tenantIds));
    List<TenantDirectoryItem> items = new ArrayList<>(rows.size());
    for (TenantRowEntity row : rows) {
      long tenantId = row.getId();
      String status = row.getStatus();
      if (status == null || status.isBlank()) {
        throw new SQLException("Tenant status is null or blank for tenantId=" + tenantId);
      }
      items.add(new TenantDirectoryItem(
          tenantId,
          row.getTenantCode(),
          row.getTenantName(),
          status
      ));
    }
    return List.copyOf(items);
  }
}
