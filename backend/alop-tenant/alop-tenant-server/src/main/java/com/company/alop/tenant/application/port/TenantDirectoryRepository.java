package com.company.alop.tenant.application.port;

import com.company.alop.tenant.api.dto.TenantDirectoryItem;
import java.sql.SQLException;
import java.util.List;

public interface TenantDirectoryRepository {

  List<TenantDirectoryItem> findByIds(List<Long> tenantIds) throws SQLException;
}
