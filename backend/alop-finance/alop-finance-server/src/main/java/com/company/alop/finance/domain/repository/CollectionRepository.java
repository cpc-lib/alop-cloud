package com.company.alop.finance.domain.repository;

import com.company.alop.finance.domain.collection.CollectionRecord;
import java.util.List;
import java.util.Optional;

public interface CollectionRepository {

  Optional<CollectionRecord> findCollection(long tenantId, long collectionId);

  List<CollectionRecord> findCollectionsByCustomer(long tenantId, long customerId);

  void save(CollectionRecord collection);
}
