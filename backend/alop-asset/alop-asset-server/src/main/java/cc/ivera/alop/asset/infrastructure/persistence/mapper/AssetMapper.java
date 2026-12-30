package cc.ivera.alop.asset.infrastructure.persistence.mapper;

import cc.ivera.alop.asset.infrastructure.persistence.entity.AppResourceCityRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.AssetRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ListingProfileRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.OfferingRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ParkingProfileRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ResourceUnitRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.SpaceRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.UtilityMeterReadingRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.UtilityMeterRowEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AssetMapper {

  int insertAsset(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("assetCode") String assetCode,
      @Param("assetName") String assetName,
      @Param("assetType") String assetType,
      @Param("ownershipType") String ownershipType,
      @Param("operationMode") String operationMode,
      @Param("status") String status,
      @Param("managementTeamId") Long managementTeamId,
      @Param("actorUserId") long actorUserId,
      @Param("now") LocalDateTime now,
      @Param("version") int version);

  AssetRowEntity findAsset(
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("scopeType") String scopeType,
      @Param("actorUserId") Long actorUserId,
      @Param("allowedTeamIds") List<Long> allowedTeamIds);

  int compareAndSubmitAsset(
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("expectedVersion") int expectedVersion,
      @Param("actorUserId") long actorUserId,
      @Param("now") LocalDateTime now);

  int insertSpace(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("parentSpaceId") Long parentSpaceId,
      @Param("spaceCode") String spaceCode,
      @Param("spaceName") String spaceName,
      @Param("spaceType") String spaceType,
      @Param("levelNo") int levelNo,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  SpaceRowEntity findSpace(
      @Param("tenantId") long tenantId,
      @Param("spaceId") long spaceId);

  int insertResourceUnit(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("spaceId") Long spaceId,
      @Param("resourceCode") String resourceCode,
      @Param("resourceName") String resourceName,
      @Param("resourceType") String resourceType,
      @Param("area") BigDecimal area,
      @Param("capacity") Integer capacity,
      @Param("rentable") int rentable,
      @Param("sellable") int sellable,
      @Param("physicalStatus") String physicalStatus,
      @Param("saleStatus") String saleStatus,
      @Param("version") int version,
      @Param("now") LocalDateTime now);

  ResourceUnitRowEntity findResourceUnit(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  ResourceUnitRowEntity findAppResourceUnit(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  ResourceUnitRowEntity findResourceUnitSaleStatus(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  List<ResourceUnitRowEntity> listAppResources(
      @Param("tenantId") long tenantId,
      @Param("resourceType") String resourceType,
      @Param("cityCode") String cityCode,
      @Param("cityName") String cityName,
      @Param("areaMin") BigDecimal areaMin,
      @Param("areaMax") BigDecimal areaMax,
      @Param("priceMin") BigDecimal priceMin,
      @Param("priceMax") BigDecimal priceMax,
      @Param("orientations") List<String> orientations,
      @Param("minDistanceMeters") Integer minDistanceMeters,
      @Param("maxDistanceMeters") Integer maxDistanceMeters,
      @Param("keywordPattern") String keywordPattern,
      @Param("sortBy") String sortBy,
      @Param("limit") int limit,
      @Param("offset") int offset);

  List<AppResourceCityRowEntity> listAppResourceCities(@Param("tenantId") long tenantId);

  ListingProfileRowEntity findListingProfile(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  int insertListingProfile(
      @Param("resourceUnitId") long resourceUnitId,
      @Param("tenantId") long tenantId,
      @Param("cityCode") String cityCode,
      @Param("cityName") String cityName,
      @Param("monthlyRent") BigDecimal monthlyRent,
      @Param("orientation") String orientation,
      @Param("distanceMeters") Integer distanceMeters,
      @Param("nearbyLandmark") String nearbyLandmark,
      @Param("districtName") String districtName,
      @Param("longitude") BigDecimal longitude,
      @Param("latitude") BigDecimal latitude,
      @Param("highlights") String highlights,
      @Param("listingStatus") String listingStatus,
      @Param("dataVersion") long dataVersion,
      @Param("now") LocalDateTime now);

  int updateListingProfile(
      @Param("resourceUnitId") long resourceUnitId,
      @Param("tenantId") long tenantId,
      @Param("cityCode") String cityCode,
      @Param("cityName") String cityName,
      @Param("monthlyRent") BigDecimal monthlyRent,
      @Param("orientation") String orientation,
      @Param("distanceMeters") Integer distanceMeters,
      @Param("nearbyLandmark") String nearbyLandmark,
      @Param("districtName") String districtName,
      @Param("longitude") BigDecimal longitude,
      @Param("latitude") BigDecimal latitude,
      @Param("highlights") String highlights,
      @Param("listingStatus") String listingStatus,
      @Param("dataVersion") long dataVersion,
      @Param("expectedDataVersion") long expectedDataVersion,
      @Param("now") LocalDateTime now);

  int markListingOffline(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("expectedDataVersion") long expectedDataVersion,
      @Param("now") LocalDateTime now);

  int bumpResourceUnitVersionCas(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int insertConflictGroup(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("groupCode") String groupCode,
      @Param("groupType") String groupType,
      @Param("name") String name);

  int insertConflictGroupMember(
      @Param("tenantId") long tenantId,
      @Param("groupId") long groupId,
      @Param("resourceUnitId") long resourceUnitId);

  List<Long> findConflictingResourceIds(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  int insertRenovationOrder(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("renovationNo") String renovationNo,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("startTime") LocalDateTime startTime,
      @Param("endTime") LocalDateTime endTime,
      @Param("reason") String reason);

  OfferingRowEntity findOffering(
      @Param("tenantId") long tenantId,
      @Param("offeringId") long offeringId);

  ResourceUnitRowEntity findResourceWithAssetForSale(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  int markResourceUnitSold(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int compareAndUpdateSaleStatus(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("expectedStatus") String expectedStatus,
      @Param("targetStatus") String targetStatus,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  Integer findOverlappingActiveRenovation(
      @Param("tenantId") long tenantId,
      @Param("resourceIds") Set<Long> resourceIds,
      @Param("startTime") LocalDateTime startTime,
      @Param("endTime") LocalDateTime endTime);

  int insertMeter(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("meterNo") String meterNo,
      @Param("utilityType") String utilityType,
      @Param("unitCode") String unitCode,
      @Param("meterScope") String meterScope,
      @Param("readingMode") String readingMode,
      @Param("multiplier") BigDecimal multiplier,
      @Param("serialNo") String serialNo,
      @Param("now") LocalDateTime now);

  UtilityMeterRowEntity findMeter(@Param("tenantId") long tenantId, @Param("meterId") long meterId);

  int insertMeterBinding(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("meterId") long meterId,
      @Param("assetId") Long assetId,
      @Param("spaceId") Long spaceId,
      @Param("resourceUnitId") Long resourceUnitId,
      @Param("allocationMethod") String allocationMethod,
      @Param("allocationRatio") BigDecimal allocationRatio,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo,
      @Param("now") LocalDateTime now);

  int insertMeterReading(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("meterId") long meterId,
      @Param("readingNo") String readingNo,
      @Param("periodStart") LocalDateTime periodStart,
      @Param("periodEnd") LocalDateTime periodEnd,
      @Param("previousReading") BigDecimal previousReading,
      @Param("currentReading") BigDecimal currentReading,
      @Param("consumption") BigDecimal consumption,
      @Param("sourceType") String sourceType,
      @Param("versionNo") int versionNo,
      @Param("supersedesReadingId") Long supersedesReadingId,
      @Param("handoverOrderId") Long handoverOrderId,
      @Param("evidenceFileId") Long evidenceFileId,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  UtilityMeterReadingRowEntity findMeterReading(
      @Param("tenantId") long tenantId,
      @Param("readingId") long readingId);

  int verifyMeterReading(
      @Param("tenantId") long tenantId,
      @Param("readingId") long readingId,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  int supersedeMeterReading(
      @Param("tenantId") long tenantId,
      @Param("readingId") long readingId,
      @Param("now") LocalDateTime now);

  ParkingProfileRowEntity findParkingProfile(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  int insertParkingProfile(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("parkingNo") String parkingNo,
      @Param("zone") String zone,
      @Param("floorNo") String floorNo,
      @Param("parkingType") String parkingType,
      @Param("indoor") int indoor,
      @Param("chargingSupported") int chargingSupported,
      @Param("chargerMeterId") Long chargerMeterId,
      @Param("vehicleSizeLimit") String vehicleSizeLimit,
      @Param("now") LocalDateTime now);

  int updateParkingProfile(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("version") int version,
      @Param("parkingNo") String parkingNo,
      @Param("zone") String zone,
      @Param("floorNo") String floorNo,
      @Param("parkingType") String parkingType,
      @Param("indoor") int indoor,
      @Param("chargingSupported") int chargingSupported,
      @Param("chargerMeterId") Long chargerMeterId,
      @Param("vehicleSizeLimit") String vehicleSizeLimit,
      @Param("now") LocalDateTime now);

  long countOutboxByStatus(@Param("status") String status);

  int markListingProfilePrelisted(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("prelistingNo") String prelistingNo,
      @Param("availableFrom") java.time.LocalDate availableFrom,
      @Param("askingRent") BigDecimal askingRent,
      @Param("incumbentCanBid") int incumbentCanBid);
}
