package com.company.alop.search.domain.reindex;

import java.util.List;
import java.util.Optional;

/**
 * Pure domain repository contract for tracking tenant search index rebuild jobs.
 */
public interface ReindexJobRepository {

  void save(ReindexJob job);

  Optional<ReindexJob> findById(long tenantId, String jobId);

  List<ReindexJob> findByTenant(long tenantId);
}
