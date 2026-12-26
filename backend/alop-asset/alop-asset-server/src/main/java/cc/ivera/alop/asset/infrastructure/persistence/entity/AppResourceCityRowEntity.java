package cc.ivera.alop.asset.infrastructure.persistence.entity;

/** Strongly-typed persistence projection for aggregated listing city counts. */
public class AppResourceCityRowEntity {
  private String cityCode;
  private String cityName;
  private Integer listingCount;

  public String getCityCode() { return cityCode; }
  public void setCityCode(String cityCode) { this.cityCode = cityCode; }
  public String getCityName() { return cityName; }
  public void setCityName(String cityName) { this.cityName = cityName; }
  public Integer getListingCount() { return listingCount; }
  public void setListingCount(Integer listingCount) { this.listingCount = listingCount; }
}
