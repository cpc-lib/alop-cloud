package cc.ivera.alop.finance.domain.repository;

import cc.ivera.alop.finance.domain.collection.CollectionRecord;
import java.util.List;
import java.util.Optional;

public interface CollectionRepository {

  Optional<CollectionRecord> findCollection(long tenantId, long collectionId);

  List<CollectionRecord> findCollectionsByCustomer(long tenantId, long customerId);

  void save(CollectionRecord collection);
}
