package cc.ivera.alop.finance.domain.repository;

import cc.ivera.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;
import java.util.Optional;

public interface UnidentifiedCollectionRepository {

  Optional<UnidentifiedCollection> findUnidentified(long tenantId, long id);

  void save(UnidentifiedCollection collection);
}
