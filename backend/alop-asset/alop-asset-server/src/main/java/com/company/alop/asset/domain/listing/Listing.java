package com.company.alop.asset.domain.listing;

import com.company.alop.asset.api.enums.ResourceSaleStatus;
import com.company.alop.asset.domain.offering.Offering;
import com.company.alop.asset.domain.offering.OfferingStatus;
import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import java.time.Instant;
import java.util.Objects;

/**
 * Listing aggregate representing a channel publication of a ResourceUnit backed by an ACTIVE Offering.
 */
public final class Listing {

  private final long id;
  private final long tenantId;
  private final String listingNo;
  private final long resourceUnitId;
  private final long offeringId;
  private final String channel;
  private final String title;
  private ListingStatus status;
  private Instant publishedAt;
  private Instant unpublishedAt;
  private int version;

  private Listing(
      long id,
      long tenantId,
      String listingNo,
      long resourceUnitId,
      long offeringId,
      String channel,
      String title,
      ListingStatus status,
      Instant publishedAt,
      Instant unpublishedAt,
      int version) {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0 || offeringId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (version < 0) {
      throw new IllegalArgumentException("version must not be negative");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.listingNo = required(listingNo, "listingNo");
    this.resourceUnitId = resourceUnitId;
    this.offeringId = offeringId;
    this.channel = required(channel, "channel");
    this.title = required(title, "title");
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.publishedAt = publishedAt;
    this.unpublishedAt = unpublishedAt;
    this.version = version;
  }

  public static Listing draft(
      long id,
      long tenantId,
      String listingNo,
      long resourceUnitId,
      long offeringId,
      String channel,
      String title) {
    return new Listing(
        id, tenantId, listingNo, resourceUnitId, offeringId, channel, title,
        ListingStatus.DRAFT, null, null, 0);
  }

  public static Listing reconstitute(
      long id,
      long tenantId,
      String listingNo,
      long resourceUnitId,
      long offeringId,
      String channel,
      String title,
      ListingStatus status,
      Instant publishedAt,
      Instant unpublishedAt,
      int version) {
    return new Listing(
        id, tenantId, listingNo, resourceUnitId, offeringId, channel, title,
        status, publishedAt, unpublishedAt, version);
  }

  public void publish(Instant now, Offering offering, ResourceUnit resource) {
    Objects.requireNonNull(now, "now must not be null");
    Objects.requireNonNull(offering, "offering must not be null");
    Objects.requireNonNull(resource, "resource must not be null");
    if (status != ListingStatus.DRAFT && status != ListingStatus.UNPUBLISHED) {
      throw new IllegalStateException("INVALID_LISTING_STATE_TRANSITION");
    }
    if (offering.tenantId() != tenantId || resource.tenantId() != tenantId) {
      throw new IllegalStateException("TENANT_MISMATCH");
    }
    if (offering.id() != offeringId || resource.id() != resourceUnitId
        || offering.resourceUnitId() != resourceUnitId) {
      throw new IllegalStateException("LISTING_OFFERING_RESOURCE_MISMATCH");
    }
    if (offering.status() != OfferingStatus.ACTIVE) {
      throw new IllegalStateException("OFFERING_NOT_ACTIVE");
    }
    if (now.isBefore(offering.validFrom()) || (offering.validTo() != null && now.isAfter(offering.validTo()))) {
      throw new IllegalStateException("OFFERING_OUTSIDE_VALIDITY");
    }
    if (resource.saleStatus() == ResourceSaleStatus.SOLD) {
      throw new IllegalStateException("RESOURCE_ALREADY_SOLD");
    }
    this.status = ListingStatus.PUBLISHED;
    this.publishedAt = now;
    this.unpublishedAt = null;
    this.version++;
  }

  public void unpublish(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    if (status != ListingStatus.PUBLISHED) {
      throw new IllegalStateException("INVALID_LISTING_STATE_TRANSITION");
    }
    this.status = ListingStatus.UNPUBLISHED;
    this.unpublishedAt = now;
    this.version++;
  }

  public void archive() {
    if (status == ListingStatus.ARCHIVED) {
      throw new IllegalStateException("INVALID_LISTING_STATE_TRANSITION");
    }
    this.status = ListingStatus.ARCHIVED;
    this.version++;
  }

  private static String required(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    return value.trim();
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String listingNo() { return listingNo; }
  public long resourceUnitId() { return resourceUnitId; }
  public long offeringId() { return offeringId; }
  public String channel() { return channel; }
  public String title() { return title; }
  public ListingStatus status() { return status; }
  public Instant publishedAt() { return publishedAt; }
  public Instant unpublishedAt() { return unpublishedAt; }
  public int version() { return version; }
}
