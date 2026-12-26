package cc.ivera.alop.ownersettlement.domain.repository;

import cc.ivera.alop.ownersettlement.domain.statement.OwnerStatement;
import java.util.List;
import java.util.Optional;

public interface OwnerStatementRepository {
  OwnerStatement save(OwnerStatement statement);
  Optional<OwnerStatement> findById(long tenantId, long statementId);
  List<OwnerStatement> findByOwner(long tenantId, long ownerId);
}
