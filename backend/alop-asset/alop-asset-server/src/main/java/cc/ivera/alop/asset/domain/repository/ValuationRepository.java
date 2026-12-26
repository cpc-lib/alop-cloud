package cc.ivera.alop.asset.domain.repository;

import cc.ivera.alop.asset.domain.valuation.Valuation;
import java.util.Optional;

public interface ValuationRepository {
  void save(Valuation valuation);

  Optional<Valuation> findById(long tenantId, long valuationId);

  Optional<Valuation> findLatestByAsset(long tenantId, long assetId);
}
