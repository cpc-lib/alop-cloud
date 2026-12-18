package com.company.alop.iam.application.service;

import java.time.Duration;
import java.util.Optional;

public interface AuthSessionStore {

  void save(AuthSession session, Duration ttl);

  Optional<AuthSession> find(String sessionId);

  void revoke(String sessionId);
}
