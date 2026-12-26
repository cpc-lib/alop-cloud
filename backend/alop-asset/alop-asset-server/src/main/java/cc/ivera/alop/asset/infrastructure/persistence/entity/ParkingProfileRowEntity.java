package cc.ivera.alop.asset.infrastructure.persistence.entity;

/** Strongly-typed persistence projection for {@code parking_space_profile} rows. */
public class ParkingProfileRowEntity {
  private Long id;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
