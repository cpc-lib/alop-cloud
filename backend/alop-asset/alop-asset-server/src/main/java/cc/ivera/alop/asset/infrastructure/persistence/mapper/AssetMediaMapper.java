package cc.ivera.alop.asset.infrastructure.persistence.mapper;

import cc.ivera.alop.asset.infrastructure.persistence.entity.ListingMediaRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ListingSyncSnapshotRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ResourceMediaRowEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** Parameterized MyBatis mapper for {@code resource_media} and {@code listing_media}. */
public interface AssetMediaMapper {

  List<ResourceMediaRowEntity> listResourceMedia(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  ResourceMediaRowEntity findResourceMedia(
      @Param("tenantId") long tenantId,
      @Param("mediaId") long mediaId);

  int insertResourceMedia(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("fileId") Long fileId,
      @Param("mediaType") String mediaType,
      @Param("roomTag") String roomTag,
      @Param("publicUrl") String publicUrl,
      @Param("thumbUrl") String thumbUrl,
      @Param("isCover") boolean isCover,
      @Param("sortOrder") int sortOrder,
      @Param("caption") String caption,
      @Param("now") LocalDateTime now);

  int clearResourceCover(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("now") LocalDateTime now);

  int setResourceCover(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("mediaId") long mediaId,
      @Param("now") LocalDateTime now);

  int updateResourceMediaOrderAndCaption(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("mediaId") long mediaId,
      @Param("sortOrder") int sortOrder,
      @Param("roomTag") String roomTag,
      @Param("caption") String caption,
      @Param("now") LocalDateTime now);

  int softDeleteResourceMedia(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("mediaId") long mediaId,
      @Param("now") LocalDateTime now);

  int deleteListingMediaByResourceAndChannel(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("channel") String channel);

  int insertListingMedia(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("listingId") long listingId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("sourceMediaId") Long sourceMediaId,
      @Param("channel") String channel,
      @Param("fileId") Long fileId,
      @Param("mediaType") String mediaType,
      @Param("roomTag") String roomTag,
      @Param("publicUrl") String publicUrl,
      @Param("thumbUrl") String thumbUrl,
      @Param("isCover") boolean isCover,
      @Param("sortOrder") int sortOrder,
      @Param("caption") String caption,
      @Param("watermarked") boolean watermarked,
      @Param("now") LocalDateTime now);

  List<ListingMediaRowEntity> listListingMedia(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("channel") String channel);

  int updateListingProfileMediaSnapshot(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("coverFileId") Long coverFileId,
      @Param("coverUrl") String coverUrl,
      @Param("galleryJson") String galleryJson,
      @Param("now") LocalDateTime now);

  ListingSyncSnapshotRowEntity findListingSyncSnapshot(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  Long findListingProfileVersion(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  int insertListingProfileGuard(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("now") LocalDateTime now);

  int bumpListingProfileVersionCas(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("expectedDataVersion") long expectedDataVersion,
      @Param("now") LocalDateTime now);
}
