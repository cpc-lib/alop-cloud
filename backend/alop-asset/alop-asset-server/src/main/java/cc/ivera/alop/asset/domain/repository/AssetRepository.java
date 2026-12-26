package cc.ivera.alop.asset.domain.repository;

import cc.ivera.alop.asset.domain.asset.Asset;
import java.util.Optional;

public interface AssetRepository {
  void save(Asset asset);

  Optional<Asset> findById(long tenantId, long assetId);

  Optional<Asset> findByCode(long tenantId, String assetCode);
}
