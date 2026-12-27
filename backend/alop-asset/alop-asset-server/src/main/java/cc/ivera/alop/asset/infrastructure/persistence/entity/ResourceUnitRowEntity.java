package cc.ivera.alop.asset.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed persistence projection for {@code resource_unit} and joined listing/asset queries. */
public class ResourceUnitRowEntity {
  private Long id;
  private Long tenantId;
  private Long assetId;
  private String assetCode;
  private Long spaceId;
  private String resourceCode;
  private String resourceName;
  private String resourceType;
  private BigDecimal area;
  private Integer capacity;
  private Boolean rentable;
  private Boolean sellable;
  private String physicalStatus;
  private String saleStatus;
  private Integer version;

  // Joined resource_listing_profile fields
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
  private String listingStatus;
  private Long dataVersion;
  private String coverUrl;
  private String galleryJson;
  private Boolean prelisted;
  private String prelistingNo;
  private java.time.LocalDate prelistAvailableFrom;
  private BigDecimal prelistAskingRent;
  private Boolean prelistIncumbentCanBid;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getAssetId() { return assetId; }
  public void setAssetId(Long assetId) { this.assetId = assetId; }
  public String getAssetCode() { return assetCode; }
  public void setAssetCode(String assetCode) { this.assetCode = assetCode; }
  public Long getSpaceId() { return spaceId; }
  public void setSpaceId(Long spaceId) { this.spaceId = spaceId; }
  public String getResourceCode() { return resourceCode; }
  public void setResourceCode(String resourceCode) { this.resourceCode = resourceCode; }
  public String getResourceName() { return resourceName; }
  public void setResourceName(String resourceName) { this.resourceName = resourceName; }
  public String getResourceType() { return resourceType; }
  public void setResourceType(String resourceType) { this.resourceType = resourceType; }
  public BigDecimal getArea() { return area; }
  public void setArea(BigDecimal area) { this.area = area; }
  public Integer getCapacity() { return capacity; }
  public void setCapacity(Integer capacity) { this.capacity = capacity; }
  public Boolean getRentable() { return rentable; }
  public void setRentable(Boolean rentable) { this.rentable = rentable; }
  public Boolean getSellable() { return sellable; }
  public void setSellable(Boolean sellable) { this.sellable = sellable; }
  public String getPhysicalStatus() { return physicalStatus; }
  public void setPhysicalStatus(String physicalStatus) { this.physicalStatus = physicalStatus; }
  public String getSaleStatus() { return saleStatus; }
  public void setSaleStatus(String saleStatus) { this.saleStatus = saleStatus; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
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
  public String getListingStatus() { return listingStatus; }
  public void setListingStatus(String listingStatus) { this.listingStatus = listingStatus; }
  public Long getDataVersion() { return dataVersion; }
  public void setDataVersion(Long dataVersion) { this.dataVersion = dataVersion; }
  public String getCoverUrl() { return coverUrl; }
  public void setCoverUrl(String coverUrl) { this.coverUrl = coverUrl; }
  public String getGalleryJson() { return galleryJson; }
  public void setGalleryJson(String galleryJson) { this.galleryJson = galleryJson; }
  public Boolean getPrelisted() { return prelisted; }
  public void setPrelisted(Boolean prelisted) { this.prelisted = prelisted; }
  public String getPrelistingNo() { return prelistingNo; }
  public void setPrelistingNo(String prelistingNo) { this.prelistingNo = prelistingNo; }
  public java.time.LocalDate getPrelistAvailableFrom() { return prelistAvailableFrom; }
  public void setPrelistAvailableFrom(java.time.LocalDate prelistAvailableFrom) { this.prelistAvailableFrom = prelistAvailableFrom; }
  public BigDecimal getPrelistAskingRent() { return prelistAskingRent; }
  public void setPrelistAskingRent(BigDecimal prelistAskingRent) { this.prelistAskingRent = prelistAskingRent; }
  public Boolean getPrelistIncumbentCanBid() { return prelistIncumbentCanBid; }
  public void setPrelistIncumbentCanBid(Boolean prelistIncumbentCanBid) { this.prelistIncumbentCanBid = prelistIncumbentCanBid; }
}
