package cc.ivera.alop.tenant.application.port;

import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import java.sql.SQLException;
import java.util.List;

public interface TenantDirectoryRepository {

  List<TenantDirectoryItem> findByIds(List<Long> tenantIds) throws SQLException;
}
