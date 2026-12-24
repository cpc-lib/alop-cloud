package com.company.alop.asset.domain.repository;

import com.company.alop.asset.domain.listing.Listing;
import java.util.Optional;

public interface ListingRepository {
  void save(Listing listing);

  Optional<Listing> findById(long tenantId, long listingId);

  Optional<Listing> findByListingNo(long tenantId, String listingNo);
}
