package cc.ivera.alop.ownersettlement.infrastructure.persistence.repository;

import cc.ivera.alop.ownersettlement.domain.repository.OwnerStatementRepository;
import cc.ivera.alop.ownersettlement.domain.statement.OwnerStatement;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class InMemoryOwnerStatementRepository implements OwnerStatementRepository {

  private final Map<String, OwnerStatement> store = new ConcurrentHashMap<>();

  @Override
  public OwnerStatement save(OwnerStatement statement) {
    store.put(statement.tenantId() + ":" + statement.id(), statement);
    return statement;
  }

  @Override
  public Optional<OwnerStatement> findById(long tenantId, long statementId) {
    return Optional.ofNullable(store.get(tenantId + ":" + statementId));
  }

  @Override
  public List<OwnerStatement> findByOwner(long tenantId, long ownerId) {
    return store.values().stream()
        .filter(s -> s.tenantId() == tenantId && s.ownerId() == ownerId)
        .toList();
  }
}
