package cc.ivera.alop.asset.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed persistence projection joining {@code resource_unit} and {@code resource_listing_profile} for Outbox sync. */
public class ListingSyncSnapshotRowEntity {
  private Long resourceUnitId;
  private Long tenantId;
  private Long assetId;
  private String resourceCode;
  private String resourceName;
  private String resourceType;
  private BigDecimal area;
  private String cityCode;
  private String cityName;
  private BigDecimal monthlyRent;
  private String orientation;
  private Integer distanceMeters;
  private String nearbyLandmark;
  private String districtName;
  private BigDecimal longitude;
  private BigDecimal latitude;
  private String highlights;
  private String coverUrl;
  private String listingStatus;
  private Long dataVersion;

  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getAssetId() { return assetId; }
  public void setAssetId(Long assetId) { this.assetId = assetId; }
  public String getResourceCode() { return resourceCode; }
  public void setResourceCode(String resourceCode) { this.resourceCode = resourceCode; }
  public String getResourceName() { return resourceName; }
  public void setResourceName(String resourceName) { this.resourceName = resourceName; }
  public String getResourceType() { return resourceType; }
  public void setResourceType(String resourceType) { this.resourceType = resourceType; }
  public BigDecimal getArea() { return area; }
  public void setArea(BigDecimal area) { this.area = area; }
  public String getCityCode() { return cityCode; }
  public void setCityCode(String cityCode) { this.cityCode = cityCode; }
  public String getCityName() { return cityName; }
  public void setCityName(String cityName) { this.cityName = cityName; }
  public BigDecimal getMonthlyRent() { return monthlyRent; }
  public void setMonthlyRent(BigDecimal monthlyRent) { this.monthlyRent = monthlyRent; }
  public String getOrientation() { return orientation; }
  public void setOrientation(String orientation) { this.orientation = orientation; }
  public Integer getDistanceMeters() { return distanceMeters; }
  public void setDistanceMeters(Integer distanceMeters) { this.distanceMeters = distanceMeters; }
  public String getNearbyLandmark() { return nearbyLandmark; }
  public void setNearbyLandmark(String nearbyLandmark) { this.nearbyLandmark = nearbyLandmark; }
  public String getDistrictName() { return districtName; }
  public void setDistrictName(String districtName) { this.districtName = districtName; }
  public BigDecimal getLongitude() { return longitude; }
  public void setLongitude(BigDecimal longitude) { this.longitude = longitude; }
  public BigDecimal getLatitude() { return latitude; }
  public void setLatitude(BigDecimal latitude) { this.latitude = latitude; }
  public String getHighlights() { return highlights; }
  public void setHighlights(String highlights) { this.highlights = highlights; }
  public String getCoverUrl() { return coverUrl; }
  public void setCoverUrl(String coverUrl) { this.coverUrl = coverUrl; }
  public String getListingStatus() { return listingStatus; }
  public void setListingStatus(String listingStatus) { this.listingStatus = listingStatus; }
  public Long getDataVersion() { return dataVersion; }
  public void setDataVersion(Long dataVersion) { this.dataVersion = dataVersion; }
}
