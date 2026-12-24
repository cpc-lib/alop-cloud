package com.company.alop.iam.domain.repository;

import com.company.alop.iam.domain.supportsession.SupportSession;
import java.util.Optional;

/** Pure domain repository port for {@link SupportSession} aggregates. */
public interface SupportSessionDomainRepository {
  Optional<SupportSession> findById(String sessionId);

  void save(SupportSession session);
}
