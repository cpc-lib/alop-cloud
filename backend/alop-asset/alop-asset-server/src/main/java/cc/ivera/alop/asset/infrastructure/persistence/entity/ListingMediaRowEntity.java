package cc.ivera.alop.asset.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code listing_media} rows. */
public class ListingMediaRowEntity {
  private Long id;
  private Long tenantId;
  private Long listingId;
  private Long resourceUnitId;
  private Long sourceMediaId;
  private String channel;
  private Long fileId;
  private String mediaType;
  private String roomTag;
  private String publicUrl;
  private String thumbUrl;
  private Boolean isCover;
  private Integer sortOrder;
  private String caption;
  private Boolean watermarked;
  private String status;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getListingId() { return listingId; }
  public void setListingId(Long listingId) { this.listingId = listingId; }
  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public Long getSourceMediaId() { return sourceMediaId; }
  public void setSourceMediaId(Long sourceMediaId) { this.sourceMediaId = sourceMediaId; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
  public Long getFileId() { return fileId; }
  public void setFileId(Long fileId) { this.fileId = fileId; }
  public String getMediaType() { return mediaType; }
  public void setMediaType(String mediaType) { this.mediaType = mediaType; }
  public String getRoomTag() { return roomTag; }
  public void setRoomTag(String roomTag) { this.roomTag = roomTag; }
  public String getPublicUrl() { return publicUrl; }
  public void setPublicUrl(String publicUrl) { this.publicUrl = publicUrl; }
  public String getThumbUrl() { return thumbUrl; }
  public void setThumbUrl(String thumbUrl) { this.thumbUrl = thumbUrl; }
  public Boolean getIsCover() { return isCover; }
  public void setIsCover(Boolean isCover) { this.isCover = isCover; }
  public Integer getSortOrder() { return sortOrder; }
  public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
  public String getCaption() { return caption; }
  public void setCaption(String caption) { this.caption = caption; }
  public Boolean getWatermarked() { return watermarked; }
  public void setWatermarked(Boolean watermarked) { this.watermarked = watermarked; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
