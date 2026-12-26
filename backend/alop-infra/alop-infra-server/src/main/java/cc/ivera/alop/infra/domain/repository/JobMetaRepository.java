package cc.ivera.alop.infra.domain.repository;

import cc.ivera.alop.infra.domain.jobmeta.JobMeta;
import java.util.List;
import java.util.Optional;

/** Domain repository port for scheduled {@link JobMeta} aggregates. */
public interface JobMetaRepository {

    JobMeta save(JobMeta jobMeta, Integer expectedVersion);

    Optional<JobMeta> findByName(long tenantId, String jobName);

    List<JobMeta> listByTenant(long tenantId);
}
