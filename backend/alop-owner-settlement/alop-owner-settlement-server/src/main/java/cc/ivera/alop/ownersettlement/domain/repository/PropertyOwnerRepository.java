package cc.ivera.alop.ownersettlement.domain.repository;

import cc.ivera.alop.ownersettlement.domain.owner.PropertyOwner;
import java.util.List;
import java.util.Optional;

public interface PropertyOwnerRepository {
  PropertyOwner save(PropertyOwner owner);
  Optional<PropertyOwner> findById(long tenantId, long ownerId);
  Optional<PropertyOwner> findByOwnerNo(long tenantId, String ownerNo);
  List<PropertyOwner> findByTenant(long tenantId);
}
