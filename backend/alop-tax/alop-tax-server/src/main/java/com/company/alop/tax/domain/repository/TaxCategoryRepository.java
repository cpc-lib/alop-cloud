package com.company.alop.tax.domain.repository;

import com.company.alop.tax.domain.taxcategory.TaxCategory;
import java.util.List;
import java.util.Optional;

/**
 * Domain repository port for {@link TaxCategory} aggregates.
 */
public interface TaxCategoryRepository {

  Optional<TaxCategory> findByCode(long tenantId, String categoryCode);

  Optional<TaxCategory> findById(long tenantId, long categoryId);

  List<TaxCategory> listVisibleToTenant(long tenantId);

  void save(TaxCategory category);

  boolean updateActiveStatus(long tenantId, long categoryId, boolean active);
}
