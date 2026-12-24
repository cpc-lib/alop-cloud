package com.company.alop.asset.domain.service;

import com.company.alop.asset.domain.event.ListingPublishedEvent;
import com.company.alop.asset.domain.listing.Listing;
import com.company.alop.asset.domain.offering.Offering;
import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import java.time.Instant;
import java.util.Objects;

/**
 * Domain service coordinating Listing publication rules across Listing, Offering, and ResourceUnit.
 */
public final class ListingPublicationDomainService {

  public ListingPublishedEvent publish(
      Listing listing,
      Offering offering,
      ResourceUnit resource,
      String eventId,
      Instant now) {
    Objects.requireNonNull(listing, "listing must not be null");
    Objects.requireNonNull(offering, "offering must not be null");
    Objects.requireNonNull(resource, "resource must not be null");
    Objects.requireNonNull(now, "now must not be null");
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    listing.publish(now, offering, resource);
    return new ListingPublishedEvent(
        eventId.trim(),
        listing.tenantId(),
        listing.id(),
        listing.listingNo(),
        listing.resourceUnitId(),
        listing.offeringId(),
        listing.channel(),
        listing.version(),
        now);
  }
}
