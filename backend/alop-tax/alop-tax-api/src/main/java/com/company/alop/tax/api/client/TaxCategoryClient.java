package com.company.alop.tax.api.client;

import com.company.alop.tax.api.dto.TaxCategoryDto;
import java.util.List;
import java.util.Optional;

/**
 * Published client contract for querying tax categories.
 */
public interface TaxCategoryClient {

  List<TaxCategoryDto> listVisibleCategories(long tenantId);

  Optional<TaxCategoryDto> findCategory(long tenantId, String categoryCode);
}
