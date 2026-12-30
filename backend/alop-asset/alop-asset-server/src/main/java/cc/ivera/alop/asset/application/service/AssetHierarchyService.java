package cc.ivera.alop.asset.application.service;

import cc.ivera.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
import cc.ivera.alop.asset.domain.model.ScheduleInterval;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;

/**
 * Application service for Asset -> Space -> ResourceUnit hierarchy, conflict groups,
 * optimistic-CAS asset submission, and availability checks.
 */
public class AssetHierarchyService {

  private final JdbcAssetRepository repository;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(16);

  public AssetHierarchyService(JdbcAssetRepository repository) {
    this(repository, DEFAULT_IDS::nextId, Clock.systemUTC(), null, null);
  }

  public AssetHierarchyService(JdbcAssetRepository repository, LongSupplier idGenerator, Clock clock) {
    this(repository, idGenerator, clock, null, null);
  }

  public AssetHierarchyService(
      JdbcAssetRepository repository,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
  }

  public static final ErrorDefinition RESOURCE_NOT_AVAILABLE =
      new ErrorDefinition("RESOURCE_NOT_AVAILABLE", 409, false, "Resource unit is not available for reservation");

  public static final ErrorDefinition CONFLICT_RENOVATION_OVERLAP =
      new ErrorDefinition("CONFLICT_RENOVATION_OVERLAP", 409, false, "Resource overlaps an active renovation window");

  public static final ErrorDefinition OFFERING_NOT_AVAILABLE =
      new ErrorDefinition("OFFERING_NOT_AVAILABLE", 409, false, "Offering is unavailable or invalid for requested window");

  public static final ErrorDefinition INVALID_LISTING_PROFILE =
      new ErrorDefinition("INVALID_LISTING_PROFILE", 400, false, "Invalid listing price, orientation, or distance");

  public static final String LISTING_PUBLISHED_EVENT = "asset.listing.published.v1";
  public static final String LISTING_OFFLINE_EVENT = "asset.listing.offline.v1";

  public static final Set<String> ALLOWED_ORIENTATIONS = Set.of(
      "SOUTH", "NORTH_SOUTH", "EAST", "WEST", "NORTH", "SOUTHEAST", "SOUTHWEST", "NORTHEAST", "NORTHWEST");

  private static final java.util.Map<String, String> CITY_CODE_TO_NAME = java.util.Map.ofEntries(
      java.util.Map.entry("SHANGHAI", "上海"),
      java.util.Map.entry("BEIJING", "北京"),
      java.util.Map.entry("SHENZHEN", "深圳"),
      java.util.Map.entry("HANGZHOU", "杭州"),
      java.util.Map.entry("GUANGZHOU", "广州"),
      java.util.Map.entry("CHENGDU", "成都"),
      java.util.Map.entry("NANJING", "南京"),
      java.util.Map.entry("SUZHOU", "苏州"),
      java.util.Map.entry("WUHAN", "武汉"),
      java.util.Map.entry("XIAN", "西安"),
      java.util.Map.entry("CHONGQING", "重庆"),
      java.util.Map.entry("TIANJIN", "天津"));

  private static final java.util.Map<String, String> CITY_NAME_TO_CODE = java.util.Map.ofEntries(
      java.util.Map.entry("上海", "SHANGHAI"),
      java.util.Map.entry("北京", "BEIJING"),
      java.util.Map.entry("深圳", "SHENZHEN"),
      java.util.Map.entry("杭州", "HANGZHOU"),
      java.util.Map.entry("广州", "GUANGZHOU"),
      java.util.Map.entry("成都", "CHENGDU"),
      java.util.Map.entry("南京", "NANJING"),
      java.util.Map.entry("苏州", "SUZHOU"),
      java.util.Map.entry("武汉", "WUHAN"),
      java.util.Map.entry("西安", "XIAN"),
      java.util.Map.entry("重庆", "CHONGQING"),
      java.util.Map.entry("天津", "TIANJIN"));

  public record ListingProfileCmd(
      String cityCode, String cityName,
      BigDecimal monthlyRent, String orientation, Integer distanceMeters,
      String nearbyLandmark, String districtName,
      BigDecimal longitude, BigDecimal latitude, String highlights) {
    public ListingProfileCmd(
        BigDecimal monthlyRent, String orientation, Integer distanceMeters,
        String nearbyLandmark, String districtName,
        BigDecimal longitude, BigDecimal latitude, String highlights) {
      this(null, null, monthlyRent, orientation, distanceMeters, nearbyLandmark, districtName, longitude, latitude, highlights);
    }

    public boolean hasAnyValue() {
      return (cityCode != null && !cityCode.isBlank())
          || (cityName != null && !cityName.isBlank())
          || monthlyRent != null
          || (orientation != null && !orientation.isBlank())
          || distanceMeters != null
          || (nearbyLandmark != null && !nearbyLandmark.isBlank())
          || (districtName != null && !districtName.isBlank())
          || longitude != null
          || latitude != null
          || (highlights != null && !highlights.isBlank());
    }
  }

  public record AvailabilityResult(boolean available, String reason, Set<Long> checkedResourceIds) {
  }

  public record ReservationVerifyItemCmd(
      long resourceUnitId, long offeringId, Instant startTime, Instant endTime) {
  }

  public record VerifiedReservationItem(
      long resourceUnitId, long offeringId, BigDecimal authoritativePrice, String currency,
      Set<Long> conflictPeerResourceIds) {
  }

  public JdbcAssetRepository.AssetRecord createAsset(
      long tenantId, long actorUserId, String assetCode, String assetName,
      String assetType, String ownershipType, String operationMode, Long managementTeamId) throws SQLException {
    long id = idGenerator.getAsLong();
    JdbcAssetRepository.AssetRecord record = new JdbcAssetRepository.AssetRecord(
        id, tenantId, assetCode.trim(), assetName.trim(), assetType.trim(),
        ownershipType.trim(), operationMode.trim(), "DRAFT", managementTeamId, 0);
    repository.insertAsset(record, actorUserId, clock.instant());
    return record;
  }

  public void submitAsset(long tenantId, long assetId, int expectedVersion, long actorUserId) throws SQLException {
    boolean updated = repository.compareAndSubmitAsset(tenantId, assetId, expectedVersion, actorUserId, clock.instant());
    if (!updated) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
  }

  public JdbcAssetRepository.SpaceRecord createSpace(
      long tenantId, long assetId, Long parentSpaceId, String spaceCode, String spaceName, String spaceType)
      throws SQLException {
    repository.findAsset(tenantId, assetId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    int levelNo = 1;
    if (parentSpaceId != null) {
      JdbcAssetRepository.SpaceRecord parent = repository.findSpace(tenantId, parentSpaceId)
          .filter(s -> s.assetId() == assetId)
          .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
      levelNo = parent.levelNo() + 1;
    }
    JdbcAssetRepository.SpaceRecord space = new JdbcAssetRepository.SpaceRecord(
        idGenerator.getAsLong(), tenantId, assetId, parentSpaceId,
        spaceCode.trim(), spaceName.trim(), spaceType.trim(), levelNo, "ACTIVE");
    repository.insertSpace(space, clock.instant());
    return space;
  }

  public JdbcAssetRepository.ResourceUnitRecord createResourceUnit(
      long tenantId, long assetId, Long spaceId, String resourceCode, String resourceName,
      String resourceType, BigDecimal area, Integer capacity, boolean rentable, boolean sellable) throws SQLException {
    return createResourceUnit(
        tenantId, assetId, spaceId, resourceCode, resourceName,
        resourceType, area, capacity, rentable, sellable, null);
  }

  public JdbcAssetRepository.ResourceUnitRecord createResourceUnit(
      long tenantId, long assetId, Long spaceId, String resourceCode, String resourceName,
      String resourceType, BigDecimal area, Integer capacity, boolean rentable, boolean sellable,
      ListingProfileCmd profile) throws SQLException {
    repository.findAsset(tenantId, assetId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    if (spaceId != null) {
      repository.findSpace(tenantId, spaceId)
          .filter(s -> s.assetId() == assetId)
          .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    }
    JdbcAssetRepository.ListingProfileRecord validatedProfile = null;
    long newUnitId = idGenerator.getAsLong();
    if (profile != null && profile.hasAnyValue()) {
      validatedProfile = validateListingProfile(tenantId, newUnitId, profile);
    }
    JdbcAssetRepository.ResourceUnitRecord unit = new JdbcAssetRepository.ResourceUnitRecord(
        newUnitId, tenantId, assetId, spaceId, resourceCode.trim(), resourceName.trim(),
        resourceType.trim(), area, capacity, rentable, sellable, "AVAILABLE",
        sellable ? "FOR_SALE" : "NOT_FOR_SALE", 0);
    Instant now = clock.instant();
    repository.insertResourceUnit(unit, now);
    if (validatedProfile != null) {
      repository.upsertListingProfile(
          validatedProfile, now, listingOutboxHook(tenantId, unit, LISTING_PUBLISHED_EVENT, now));
    }
    return unit;
  }

  public JdbcAssetRepository.ListingProfileRecord upsertListingProfile(
      long tenantId, long resourceUnitId, ListingProfileCmd profile) throws SQLException {
    JdbcAssetRepository.ResourceUnitRecord unit = repository.findResourceUnit(tenantId, resourceUnitId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    JdbcAssetRepository.ListingProfileRecord record = validateListingProfile(tenantId, resourceUnitId, profile);
    Instant now = clock.instant();
    return repository.upsertListingProfile(
        record, now, listingOutboxHook(tenantId, unit, LISTING_PUBLISHED_EVENT, now));
  }

  /**
   * Logically takes a listing offline ({@code listing_status = OFFLINE}), increments {@code data_version},
   * and atomically enqueues {@code asset.listing.offline.v1} into {@code mq_outbox} (no ES dual write).
   */
  public JdbcAssetRepository.ListingProfileRecord offlineListing(long tenantId, long resourceUnitId)
      throws SQLException {
    JdbcAssetRepository.ResourceUnitRecord unit = repository.findResourceUnit(tenantId, resourceUnitId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    Instant now = clock.instant();
    return repository.markListingOffline(
            tenantId, resourceUnitId, now, listingOutboxHook(tenantId, unit, LISTING_OFFLINE_EVENT, now))
        .orElseThrow(() -> new BusinessException(RESOURCE_NOT_AVAILABLE));
  }

  private JdbcAssetRepository.ListingOutboxHook listingOutboxHook(
      long tenantId, JdbcAssetRepository.ResourceUnitRecord unit, String eventType, Instant now) {
    return (conn, persisted) -> {
      if (outboxStore == null || internalContextProvider == null) {
        return;
      }
      String eventId = "evt-" + UUID.randomUUID();
      String payload = buildListingEventJson(eventId, eventType, tenantId, unit, persisted, now);
      OutboxEvent evt = new OutboxEvent(
          idGenerator.getAsLong(), tenantId, eventId, "Listing",
          Long.toString(persisted.resourceUnitId()), (int) persisted.dataVersion(),
          eventType, "1.0", payload);
      outboxStore.enqueue(conn, internalContextProvider.context(), "alop-asset", evt);
    };
  }

  static String buildListingEventJson(
      String eventId, String eventType, long tenantId,
      JdbcAssetRepository.ResourceUnitRecord unit,
      JdbcAssetRepository.ListingProfileRecord p, Instant now) {
    StringBuilder sb = new StringBuilder(512);
    sb.append("{\"eventId\":\"").append(eventId)
        .append("\",\"eventType\":\"").append(eventType)
        .append("\",\"eventVersion\":\"1.0\"")
        .append(",\"aggregateType\":\"Listing\",\"aggregateId\":\"").append(p.resourceUnitId())
        .append("\",\"aggregateVersion\":").append(p.dataVersion())
        .append(",\"tenantId\":\"").append(tenantId)
        .append("\",\"traceId\":\"").append(eventId)
        .append("\",\"occurredAt\":\"").append(now)
        .append("\",\"data\":{\"resourceUnitId\":").append(p.resourceUnitId())
        .append(",\"assetId\":").append(unit.assetId())
        .append(",\"resourceCode\":\"").append(escapeJson(unit.resourceCode()))
        .append("\",\"resourceName\":\"").append(escapeJson(unit.resourceName()))
        .append("\",\"resourceType\":\"").append(escapeJson(unit.resourceType()))
        .append("\",\"status\":\"").append(escapeJson(p.listingStatus()))
        .append("\",\"dataVersion\":").append(p.dataVersion());
    appendJsonDecimal(sb, "area", unit.area());
    appendJsonString(sb, "cityCode", p.cityCode());
    appendJsonString(sb, "cityName", p.cityName());
    appendJsonDecimal(sb, "monthlyRent", p.monthlyRent());
    appendJsonString(sb, "orientation", p.orientation());
    if (p.distanceMeters() != null) sb.append(",\"distanceMeters\":").append(p.distanceMeters());
    appendJsonString(sb, "nearbyLandmark", p.nearbyLandmark());
    appendJsonString(sb, "districtName", p.districtName());
    appendJsonDecimal(sb, "longitude", p.longitude());
    appendJsonDecimal(sb, "latitude", p.latitude());
    appendJsonString(sb, "highlights", p.highlights());
    appendJsonString(sb, "coverUrl", p.coverUrl());
    sb.append("}}");
    return sb.toString();
  }

  private static void appendJsonString(StringBuilder sb, String key, String value) {
    if (value != null && !value.isBlank()) {
      sb.append(",\"").append(key).append("\":\"").append(escapeJson(value)).append("\"");
    }
  }

  private static void appendJsonDecimal(StringBuilder sb, String key, BigDecimal value) {
    if (value != null) {
      sb.append(",\"").append(key).append("\":").append(value.toPlainString());
    }
  }

  private static JdbcAssetRepository.ListingProfileRecord validateListingProfile(
      long tenantId, long resourceUnitId, ListingProfileCmd profile) {
    if (profile == null) {
      throw new BusinessException(INVALID_LISTING_PROFILE);
    }
    if (profile.monthlyRent() != null && profile.monthlyRent().compareTo(BigDecimal.ZERO) < 0) {
      throw new BusinessException(INVALID_LISTING_PROFILE);
    }
    if (profile.distanceMeters() != null && profile.distanceMeters() < 0) {
      throw new BusinessException(INVALID_LISTING_PROFILE);
    }
    String normOrientation = null;
    if (profile.orientation() != null && !profile.orientation().isBlank()) {
      normOrientation = profile.orientation().trim().toUpperCase(java.util.Locale.ROOT);
      if (!ALLOWED_ORIENTATIONS.contains(normOrientation)) {
        throw new BusinessException(INVALID_LISTING_PROFILE);
      }
    }
    String rawCityCode = trimToNull(profile.cityCode());
    String normCityCode = rawCityCode != null ? rawCityCode.toUpperCase(java.util.Locale.ROOT) : null;
    String normCityName = normalizeCityName(profile.cityName());
    if (normCityName == null && normCityCode != null) {
      normCityName = CITY_CODE_TO_NAME.getOrDefault(normCityCode, normCityCode);
    }
    if (normCityCode == null && normCityName != null) {
      normCityCode = CITY_NAME_TO_CODE.getOrDefault(normCityName, normCityName.toUpperCase(java.util.Locale.ROOT));
    }
    String landmark = trimToNull(profile.nearbyLandmark());
    String district = trimToNull(profile.districtName());
    String highlights = trimToNull(profile.highlights());
    return new JdbcAssetRepository.ListingProfileRecord(
        resourceUnitId, tenantId, normCityCode, normCityName, profile.monthlyRent(), normOrientation,
        profile.distanceMeters(), landmark, district,
        profile.longitude(), profile.latitude(), highlights);
  }

  private static String normalizeCityName(String value) {
    String t = trimToNull(value);
    if (t == null) return null;
    if (t.length() > 1 && t.endsWith("市")) {
      return t.substring(0, t.length() - 1);
    }
    return t;
  }

  private static String trimToNull(String value) {
    if (value == null) return null;
    String t = value.trim();
    return t.isEmpty() ? null : t;
  }

  public long createConflictGroup(long tenantId, String groupCode, String groupType, String name) throws SQLException {
    long id = idGenerator.getAsLong();
    repository.insertConflictGroup(id, tenantId, groupCode.trim(), groupType.trim(), name.trim());
    return id;
  }

  public void addConflictGroupMember(long tenantId, long groupId, long resourceUnitId) throws SQLException {
    repository.findResourceUnit(tenantId, resourceUnitId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    repository.addConflictGroupMember(tenantId, groupId, resourceUnitId);
  }

  public long scheduleRenovation(
      long tenantId, String renovationNo, long resourceUnitId,
      Instant startTime, Instant endTime, String reason) throws SQLException {
    if (startTime == null || endTime == null || !endTime.isAfter(startTime)) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    ScheduleInterval interval = new ScheduleInterval(startTime, endTime);
    long id = idGenerator.getAsLong();
    repository.scheduleRenovationAtomically(
        id, tenantId, renovationNo.trim(), resourceUnitId,
        interval.start(), interval.end(), reason, clock.instant());
    return id;
  }

  public AvailabilityResult checkAvailability(long tenantId, long resourceUnitId, Instant startTime, Instant endTime)
      throws SQLException {
    if (startTime == null || endTime == null || !endTime.isAfter(startTime)) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    JdbcAssetRepository.ResourceUnitRecord unit = repository.findResourceUnit(tenantId, resourceUnitId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    if (!unit.rentable() || !"AVAILABLE".equals(unit.physicalStatus())) {
      return new AvailabilityResult(false, "RESOURCE_NOT_AVAILABLE", Set.of(resourceUnitId));
    }
    Set<Long> conflictScope = repository.findConflictingResourceIds(tenantId, resourceUnitId);
    if (repository.hasOverlappingActiveRenovation(tenantId, conflictScope, startTime, endTime)) {
      return new AvailabilityResult(false, "CONFLICT_RENOVATION_OVERLAP", conflictScope);
    }
    return new AvailabilityResult(true, "AVAILABLE", conflictScope);
  }

  /**
   * Authoritatively validates reservation items against live resource_unit status,
   * active conflict-group peers, overlapping renovation orders, and active offering pricing.
   */
  public List<VerifiedReservationItem> verifyReservationItems(
      long tenantId, List<ReservationVerifyItemCmd> items) throws SQLException {
    if (tenantId <= 0 || items == null || items.isEmpty()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    List<VerifiedReservationItem> verified = new ArrayList<>(items.size());
    for (ReservationVerifyItemCmd item : items) {
      if (item == null || item.resourceUnitId() <= 0 || item.offeringId() <= 0
          || item.startTime() == null || item.endTime() == null || !item.endTime().isAfter(item.startTime())) {
        throw new BusinessException(OFFERING_NOT_AVAILABLE);
      }
      JdbcAssetRepository.ResourceUnitRecord unit = repository.findResourceUnit(tenantId, item.resourceUnitId())
          .orElseThrow(() -> new BusinessException(RESOURCE_NOT_AVAILABLE));
      if (!unit.rentable() || !"AVAILABLE".equals(unit.physicalStatus())
          || "SOLD".equals(unit.saleStatus()) || "SALE_RESERVED".equals(unit.saleStatus())) {
        throw new BusinessException(RESOURCE_NOT_AVAILABLE);
      }
      Set<Long> conflictScope = repository.findConflictingResourceIds(tenantId, item.resourceUnitId());
      if (repository.hasOverlappingActiveRenovation(tenantId, conflictScope, item.startTime(), item.endTime())) {
        throw new BusinessException(CONFLICT_RENOVATION_OVERLAP);
      }
      JdbcAssetRepository.OfferingRecord offering = repository.findOffering(tenantId, item.offeringId())
          .orElseThrow(() -> new BusinessException(OFFERING_NOT_AVAILABLE));
      if (offering.resourceUnitId() != item.resourceUnitId() || !"ACTIVE".equals(offering.status())) {
        throw new BusinessException(OFFERING_NOT_AVAILABLE);
      }
      if (item.startTime().isBefore(offering.validFrom())
          || (offering.validTo() != null && item.endTime().isAfter(offering.validTo()))) {
        throw new BusinessException(OFFERING_NOT_AVAILABLE);
      }
      long durationMinutes = Duration.between(item.startTime(), item.endTime()).toMinutes();
      if ((offering.minDurationMinutes() != null && durationMinutes < offering.minDurationMinutes())
          || (offering.maxDurationMinutes() != null && durationMinutes > offering.maxDurationMinutes())) {
        throw new BusinessException(OFFERING_NOT_AVAILABLE);
      }
      BigDecimal price = offering.guidancePrice() != null ? offering.guidancePrice() : offering.basePrice();
      if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
        throw new BusinessException(OFFERING_NOT_AVAILABLE);
      }
      Set<Long> peers = new LinkedHashSet<>(conflictScope);
      peers.remove(item.resourceUnitId());
      verified.add(new VerifiedReservationItem(
          item.resourceUnitId(), item.offeringId(), price, offering.currency(), Set.copyOf(peers)));
    }
    return List.copyOf(verified);
  }

  public record SaleVerifyItemView(
      long resourceUnitId, long assetId, String resourceCode, BigDecimal area,
      String saleStatus, int version, Set<Long> conflictPeerResourceIds) {}

  public List<SaleVerifyItemView> verifySaleItems(long tenantId, List<Long> resourceUnitIds) throws SQLException {
    if (tenantId <= 0 || resourceUnitIds == null || resourceUnitIds.isEmpty()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    List<SaleVerifyItemView> result = new ArrayList<>(resourceUnitIds.size());
    for (Long id : resourceUnitIds) {
      if (id == null || id <= 0) {
        throw new BusinessException(RESOURCE_NOT_AVAILABLE);
      }
      JdbcAssetRepository.ResourceUnitRecord unit = repository.findResourceUnit(tenantId, id)
          .orElseThrow(() -> new BusinessException(RESOURCE_NOT_AVAILABLE));
      if (!unit.sellable() || !"FOR_SALE".equals(unit.saleStatus())) {
        throw new BusinessException(RESOURCE_NOT_AVAILABLE);
      }
      Set<Long> peers = new LinkedHashSet<>(repository.findConflictingResourceIds(tenantId, id));
      peers.remove(id);
      result.add(new SaleVerifyItemView(
          unit.id(), unit.assetId(), unit.resourceCode(), unit.area(), unit.saleStatus(),
          unit.version(), Set.copyOf(peers)));
    }
    return List.copyOf(result);
  }

  public void reserveResourceForSale(long tenantId, long resourceUnitId, int expectedVersion) throws SQLException {
    boolean ok = repository.compareAndUpdateSaleStatus(
        tenantId, resourceUnitId, "FOR_SALE", "SALE_RESERVED", expectedVersion, clock.instant());
    if (!ok) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
  }

  public void releaseResourceFromSale(long tenantId, long resourceUnitId, int expectedVersion) throws SQLException {
    boolean ok = repository.compareAndUpdateSaleStatus(
        tenantId, resourceUnitId, "SALE_RESERVED", "FOR_SALE", expectedVersion, clock.instant());
    if (!ok) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
  }

  /**
   * Marks a sellable {@code resource_unit} as {@code SOLD} via optimistic CAS and atomically enqueues
   * {@code asset.resource.sold.v1} into {@code mq_outbox} when configured.
   */
  public JdbcAssetRepository.SoldResourceSnapshot markResourceSold(
      long tenantId, long resourceUnitId, int expectedVersion, String listingNo, Long buyerCustomerId)
      throws SQLException {
    if (tenantId <= 0 || resourceUnitId <= 0 || listingNo == null || listingNo.isBlank()) {
      throw new IllegalArgumentException("tenantId, resourceUnitId, and listingNo are required");
    }
    Instant now = clock.instant();
    String cleanListing = listingNo.trim();
    try {
      JdbcAssetRepository.SoldResourceSnapshot snapshot = repository.markResourceUnitSold(
          tenantId,
          resourceUnitId,
          expectedVersion,
          now,
          (conn, snap) -> {
            if (outboxStore == null || internalContextProvider == null) {
              return;
            }
            String eventId = "evt-" + UUID.randomUUID();
            String buyerField = buyerCustomerId == null ? "null" : Long.toString(buyerCustomerId);
            String payload = "{\"eventId\":\"" + eventId
                + "\",\"eventType\":\"asset.resource.sold.v1\",\"eventVersion\":\"1.0\""
                + ",\"aggregateType\":\"Asset\",\"aggregateId\":\"" + snap.assetId()
                + "\",\"aggregateVersion\":" + snap.newVersion()
                + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
                + "\",\"occurredAt\":\"" + now
                + "\",\"data\":{\"assetId\":" + snap.assetId()
                + ",\"assetCode\":\"" + escapeJson(snap.assetCode())
                + "\",\"resourceUnitId\":" + snap.resourceUnitId()
                + ",\"soldAt\":\"" + now
                + "\",\"listingNo\":\"" + escapeJson(cleanListing)
                + "\",\"buyerCustomerId\":" + buyerField + "}}";
            OutboxEvent evt = new OutboxEvent(
                idGenerator.getAsLong(), tenantId, eventId, "Asset",
                Long.toString(snap.assetId()), snap.newVersion(), "asset.resource.sold.v1", "1.0", payload);
            outboxStore.enqueue(conn, internalContextProvider.context(), "alop-asset", evt);
          });
      if (snapshot == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      return snapshot;
    } catch (IllegalStateException ex) {
      if ("RESOURCE_NOT_SELLABLE".equals(ex.getMessage())) {
        throw new BusinessException(RESOURCE_NOT_AVAILABLE);
      }
      if ("OPTIMISTIC_LOCK_CONFLICT".equals(ex.getMessage())) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      throw ex;
    }
  }

  public JdbcAssetRepository.SoldResourceSnapshot markResourceSoldOnConnection(
      java.sql.Connection txConn,
      long tenantId,
      long resourceUnitId,
      int expectedVersion,
      String listingNo,
      Long buyerCustomerId) throws SQLException {
    if (tenantId <= 0 || resourceUnitId <= 0 || listingNo == null || listingNo.isBlank()) {
      throw new IllegalArgumentException("tenantId, resourceUnitId, and listingNo are required");
    }
    Instant now = clock.instant();
    String cleanListing = listingNo.trim();
    try {
      JdbcAssetRepository.SoldResourceSnapshot snapshot = repository.markResourceUnitSoldOnConnection(
          txConn,
          tenantId,
          resourceUnitId,
          expectedVersion,
          now,
          (conn, snap) -> {
            if (outboxStore == null || internalContextProvider == null) {
              return;
            }
            String eventId = "evt-" + UUID.randomUUID();
            String buyerField = buyerCustomerId == null ? "null" : Long.toString(buyerCustomerId);
            String payload = "{\"eventId\":\"" + eventId
                + "\",\"eventType\":\"asset.resource.sold.v1\",\"eventVersion\":\"1.0\""
                + ",\"aggregateType\":\"Asset\",\"aggregateId\":\"" + snap.assetId()
                + "\",\"aggregateVersion\":" + snap.newVersion()
                + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
                + "\",\"occurredAt\":\"" + now
                + "\",\"data\":{\"assetId\":" + snap.assetId()
                + ",\"assetCode\":\"" + escapeJson(snap.assetCode())
                + "\",\"resourceUnitId\":" + snap.resourceUnitId()
                + ",\"soldAt\":\"" + now
                + "\",\"listingNo\":\"" + escapeJson(cleanListing)
                + "\",\"buyerCustomerId\":" + buyerField + "}}";
            OutboxEvent evt = new OutboxEvent(
                idGenerator.getAsLong(), tenantId, eventId, "Asset",
                Long.toString(snap.assetId()), snap.newVersion(), "asset.resource.sold.v1", "1.0", payload);
            outboxStore.enqueue(conn, internalContextProvider.context(), "alop-asset", evt);
          });
      if (snapshot == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      return snapshot;
    } catch (IllegalStateException ex) {
      if ("RESOURCE_NOT_SELLABLE".equals(ex.getMessage())) {
        throw new BusinessException(RESOURCE_NOT_AVAILABLE);
      }
      if ("OPTIMISTIC_LOCK_CONFLICT".equals(ex.getMessage())) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      throw ex;
    }
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
