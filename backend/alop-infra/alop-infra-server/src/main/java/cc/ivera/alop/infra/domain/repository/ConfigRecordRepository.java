package cc.ivera.alop.infra.domain.repository;

import cc.ivera.alop.infra.domain.config.ConfigRecord;
import java.util.List;
import java.util.Optional;

/** Domain repository port for versioned tenant {@link ConfigRecord} entries. */
public interface ConfigRecordRepository {

    ConfigRecord save(ConfigRecord record, Integer expectedVersion);

    Optional<ConfigRecord> findByKey(long tenantId, String configKey);

    List<ConfigRecord> listByTenant(long tenantId);
}
