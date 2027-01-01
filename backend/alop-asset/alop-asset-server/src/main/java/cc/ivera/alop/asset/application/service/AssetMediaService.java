package cc.ivera.alop.asset.application.service;

import cc.ivera.alop.asset.infrastructure.persistence.entity.ListingMediaRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ListingSyncSnapshotRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ResourceMediaRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.mapper.AssetMediaMapper;
import cc.ivera.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Manages private resource media ({@code resource_media}) and channel-scoped listing display
 * snapshots ({@code listing_media}), keeping {@code resource_listing_profile.cover_url} and
 * {@code gallery_json} synchronized for fast catalog reads and Elasticsearch indexing.
 */
public class AssetMediaService {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Set<String> ALLOWED_MEDIA_TYPES = Set.of("IMAGE", "FLOOR_PLAN", "VIDEO", "VR");
  private static final Set<String> ALLOWED_ROOM_TAGS = Set.of(
      "EXTERIOR", "LIVING", "BEDROOM", "KITCHEN", "BATHROOM", "LOBBY", "FLOOR_PLAN", "PARKING", "SHOPFRONT");
  private static final Set<String> ALLOWED_CHANNELS = Set.of("MINIAPP", "WEB", "BROKER");

  public record MediaItemView(
      long id,
      long resourceUnitId,
      Long fileId,
      String mediaType,
      String roomTag,
      String publicUrl,
      String thumbUrl,
      boolean isCover,
      int sortOrder,
      String caption,
      String channel,
      boolean watermarked) {}

  public record GallerySnapshotItem(
      Long fileId, String url, String thumbUrl, String mediaType, String roomTag, String caption, int sortOrder) {}

  public record AddResourceMediaCmd(
      long assetId,
      Long fileId,
      String mediaType,
      String roomTag,
      String publicUrl,
      String thumbUrl,
      boolean isCover,
      Integer sortOrder,
      String caption) {}

  public record ReorderMediaItem(long mediaId, int sortOrder, String roomTag, String caption) {}

  public record PublishListingMediaCmd(long listingId, String channel, boolean watermarked) {}

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;

  public AssetMediaService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this(sqlSessionFactory, idGenerator, clock, null, null);
  }

  public AssetMediaService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
  }

  public List<MediaItemView> listResourceMedia(long tenantId, long resourceUnitId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AssetMediaMapper.class).listResourceMedia(tenantId, resourceUnitId).stream()
          .map(AssetMediaService::toView)
          .toList();
    }
  }

  public List<MediaItemView> listListingMedia(long tenantId, long resourceUnitId, String channel) {
    String normChannel = normalizeChannel(channel);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AssetMediaMapper mapper = session.getMapper(AssetMediaMapper.class);
      List<ListingMediaRowEntity> published = mapper.listListingMedia(tenantId, resourceUnitId, normChannel);
      if (!published.isEmpty()) {
        return published.stream().map(AssetMediaService::toView).toList();
      }
      // Fallback to active resource media if channel snapshot has not been explicitly customized yet.
      return mapper.listResourceMedia(tenantId, resourceUnitId).stream()
          .map(AssetMediaService::toView)
          .toList();
    }
  }

  public MediaItemView addResourceMedia(long tenantId, long resourceUnitId, AddResourceMediaCmd cmd) {
    if (cmd == null || cmd.publicUrl() == null || cmd.publicUrl().isBlank()) {
      throw new IllegalArgumentException("publicUrl must not be blank");
    }
    String mediaType = normalizeMediaType(cmd.mediaType());
    String roomTag = normalizeRoomTag(cmd.roomTag());
    String url = cmd.publicUrl().trim();
    String thumbUrl = (cmd.thumbUrl() != null && !cmd.thumbUrl().isBlank()) ? cmd.thumbUrl().trim() : url;
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

    return inSerializedMediaTransaction(tenantId, resourceUnitId, now, (mapper, conn) -> {
      List<ResourceMediaRowEntity> existing = mapper.listResourceMedia(tenantId, resourceUnitId);
      int sortOrder = cmd.sortOrder() != null ? cmd.sortOrder() : existing.size() + 1;
      boolean makeCover = cmd.isCover() || existing.isEmpty();
      if (makeCover) {
        mapper.clearResourceCover(tenantId, resourceUnitId, now);
      }
      long id = idGenerator.getAsLong();
      mapper.insertResourceMedia(
          id, tenantId, cmd.assetId() > 0 ? cmd.assetId() : 0L, resourceUnitId, cmd.fileId(),
          mediaType, roomTag, url, thumbUrl, makeCover, sortOrder, trimOrNull(cmd.caption()), now);
      syncProfileSnapshot(mapper, tenantId, resourceUnitId, now);
      return toView(mapper.findResourceMedia(tenantId, id));
    });
  }

  public List<MediaItemView> setCover(long tenantId, long resourceUnitId, long mediaId) {
    Instant instant = clock.instant();
    LocalDateTime now = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    return inSerializedMediaTransaction(tenantId, resourceUnitId, now, (mapper, conn) -> {
      mapper.clearResourceCover(tenantId, resourceUnitId, now);
      mapper.setResourceCover(tenantId, resourceUnitId, mediaId, now);
      syncProfileSnapshot(mapper, tenantId, resourceUnitId, now);
      enqueueListingPublishedIfActive(conn, mapper, tenantId, resourceUnitId, instant);
      return mapper.listResourceMedia(tenantId, resourceUnitId).stream()
          .map(AssetMediaService::toView)
          .toList();
    });
  }

  public List<MediaItemView> reorder(long tenantId, long resourceUnitId, List<ReorderMediaItem> items) {
    Instant instant = clock.instant();
    LocalDateTime now = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    return inSerializedMediaTransaction(tenantId, resourceUnitId, now, (mapper, conn) -> {
      if (items != null) {
        List<ReorderMediaItem> sortedItems = items.stream()
            .filter(Objects::nonNull)
            .sorted(java.util.Comparator.comparingLong(ReorderMediaItem::mediaId))
            .toList();
        for (ReorderMediaItem item : sortedItems) {
          String tag = (item.roomTag() != null && !item.roomTag().isBlank()) ? normalizeRoomTag(item.roomTag()) : null;
          mapper.updateResourceMediaOrderAndCaption(
              tenantId, resourceUnitId, item.mediaId(), item.sortOrder(), tag, trimOrNull(item.caption()), now);
        }
      }
      syncProfileSnapshot(mapper, tenantId, resourceUnitId, now);
      enqueueListingPublishedIfActive(conn, mapper, tenantId, resourceUnitId, instant);
      return mapper.listResourceMedia(tenantId, resourceUnitId).stream()
          .map(AssetMediaService::toView)
          .toList();
    });
  }

  public List<MediaItemView> softDelete(long tenantId, long resourceUnitId, long mediaId) {
    Instant instant = clock.instant();
    LocalDateTime now = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    return inSerializedMediaTransaction(tenantId, resourceUnitId, now, (mapper, conn) -> {
      mapper.softDeleteResourceMedia(tenantId, resourceUnitId, mediaId, now);
      List<ResourceMediaRowEntity> remaining = mapper.listResourceMedia(tenantId, resourceUnitId);
      if (!remaining.isEmpty() && remaining.stream().noneMatch(r -> Boolean.TRUE.equals(r.getIsCover()))) {
        mapper.setResourceCover(tenantId, resourceUnitId, remaining.get(0).getId(), now);
      }
      syncProfileSnapshot(mapper, tenantId, resourceUnitId, now);
      enqueueListingPublishedIfActive(conn, mapper, tenantId, resourceUnitId, instant);
      return mapper.listResourceMedia(tenantId, resourceUnitId).stream()
          .map(AssetMediaService::toView)
          .toList();
    });
  }

  public List<MediaItemView> publishToListing(long tenantId, long resourceUnitId, PublishListingMediaCmd cmd) {
    String channel = normalizeChannel(cmd != null ? cmd.channel() : "MINIAPP");
    long listingId = (cmd != null && cmd.listingId() > 0) ? cmd.listingId() : resourceUnitId;
    boolean watermarked = cmd != null && cmd.watermarked();
    Instant instant = clock.instant();
    LocalDateTime now = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);

    return inSerializedMediaTransaction(tenantId, resourceUnitId, now, (mapper, conn) -> {
      List<ResourceMediaRowEntity> active = mapper.listResourceMedia(tenantId, resourceUnitId);
      mapper.deleteListingMediaByResourceAndChannel(tenantId, resourceUnitId, channel);
      int order = 1;
      for (ResourceMediaRowEntity rm : active) {
        mapper.insertListingMedia(
            idGenerator.getAsLong(), tenantId, listingId, resourceUnitId, rm.getId(), channel,
            rm.getFileId(), rm.getMediaType(), rm.getRoomTag(), rm.getPublicUrl(), rm.getThumbUrl(),
            Boolean.TRUE.equals(rm.getIsCover()), order++, rm.getCaption(), watermarked, now);
      }
      syncProfileSnapshot(mapper, tenantId, resourceUnitId, now);
      enqueueListingPublishedIfActive(conn, mapper, tenantId, resourceUnitId, instant);
      return mapper.listListingMedia(tenantId, resourceUnitId, channel).stream()
          .map(AssetMediaService::toView)
          .toList();
    });
  }

  /**
   * Serializes concurrent media mutations per {@code (tenantId, resourceUnitId)} by bumping
   * {@code resource_listing_profile.data_version} FIRST inside the TX (before any SELECT opens
   * MySQL RR's ReadView) so stale covers can never overwrite newer snapshots or ES events (P1-18).
   */
  private <T> T inSerializedMediaTransaction(
      long tenantId, long resourceUnitId, LocalDateTime now, TxWork<T> work) {
    for (int attempt = 0; attempt < 6; attempt++) {
      Long expectedVersion = readListingProfileVersionBestEffort(tenantId, resourceUnitId, now);
      try {
        return inLocalTransaction((mapper, conn) -> {
          if (expectedVersion != null
              && mapper.bumpListingProfileVersionCas(tenantId, resourceUnitId, expectedVersion, now) != 1) {
            throw new MediaCasRetryException();
          }
          return work.apply(mapper, conn);
        });
      } catch (MediaCasRetryException retry) {
        if (attempt == 5) {
          throw new cc.ivera.alop.framework.common.error.BusinessException(
              cc.ivera.alop.framework.common.error.CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
    }
    throw new cc.ivera.alop.framework.common.error.BusinessException(
        cc.ivera.alop.framework.common.error.CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
  }

  private Long readListingProfileVersionBestEffort(long tenantId, long resourceUnitId, LocalDateTime now) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AssetMediaMapper mapper = session.getMapper(AssetMediaMapper.class);
      Long version = mapper.findListingProfileVersion(tenantId, resourceUnitId);
      if (version != null) {
        return version;
      }
      try {
        if (mapper.insertListingProfileGuard(tenantId, resourceUnitId, now) == 1) {
          return 1L;
        }
      } catch (RuntimeException dupIgnored) {
        // Concurrent initialization won; fall through and read persisted data_version.
      }
      return mapper.findListingProfileVersion(tenantId, resourceUnitId);
    } catch (RuntimeException ex) {
      return null;
    }
  }

  private static final class MediaCasRetryException extends RuntimeException {}

  @FunctionalInterface
  private interface TxWork<T> {
    T apply(AssetMediaMapper mapper, Connection conn) throws SQLException;
  }

  /**
   * Executes mapper + {@code JdbcOutboxStore} operations inside a real local JDBC transaction
   * under both standalone MyBatis ({@code JdbcTransaction}) and Spring Boot
   * ({@code SpringManagedTransaction} where {@code openSession(false)} leaves {@code autoCommit=true}).
   */
  private <T> T inLocalTransaction(TxWork<T> work) {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      AssetMediaMapper mapper = session.getMapper(AssetMediaMapper.class);
      Connection conn = session.getConnection();
      boolean manageAutoCommit = false;
      try {
        if (conn.getAutoCommit()) {
          conn.setAutoCommit(false);
          manageAutoCommit = true;
        }
        T result = work.apply(mapper, conn);
        if (manageAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        return result;
      } catch (RuntimeException ex) {
        rollbackQuietly(session, conn, manageAutoCommit);
        throw ex;
      } catch (SQLException ex) {
        rollbackQuietly(session, conn, manageAutoCommit);
        throw new IllegalStateException("Media transaction failed", ex);
      } finally {
        if (manageAutoCommit) {
          try {
            conn.setAutoCommit(true);
          } catch (SQLException ignored) {
            // Connection pool resets autoCommit on return
          }
        }
      }
    }
  }

  private static void rollbackQuietly(SqlSession session, Connection conn, boolean manageAutoCommit) {
    try {
      if (manageAutoCommit) {
        conn.rollback();
      } else {
        session.rollback();
      }
    } catch (SQLException ignored) {
      // Preserve original exception
    }
  }

  private void enqueueListingPublishedIfActive(
      Connection conn, AssetMediaMapper mapper, long tenantId, long resourceUnitId, Instant now) {
    if (outboxStore == null || internalContextProvider == null) {
      return;
    }
    ListingSyncSnapshotRowEntity snap = mapper.findListingSyncSnapshot(tenantId, resourceUnitId);
    if (snap == null || !"PUBLISHED".equalsIgnoreCase(snap.getListingStatus())) {
      return;
    }
    long dataVersion = snap.getDataVersion() == null ? 1L : snap.getDataVersion();
    JdbcAssetRepository.ResourceUnitRecord unit = new JdbcAssetRepository.ResourceUnitRecord(
        snap.getResourceUnitId(), snap.getTenantId(), snap.getAssetId(), null,
        snap.getResourceCode(), snap.getResourceName(), snap.getResourceType(),
        snap.getArea(), null, true, false, "AVAILABLE", "NOT_FOR_SALE", 0);
    JdbcAssetRepository.ListingProfileRecord profile = new JdbcAssetRepository.ListingProfileRecord(
        snap.getResourceUnitId(), snap.getTenantId(), snap.getCityCode(), snap.getCityName(),
        snap.getMonthlyRent(), snap.getOrientation(), snap.getDistanceMeters(),
        snap.getNearbyLandmark(), snap.getDistrictName(),
        snap.getLongitude(), snap.getLatitude(), snap.getHighlights(),
        snap.getListingStatus(), dataVersion, snap.getCoverUrl());
    String eventId = "evt-" + UUID.randomUUID();
    String payload = AssetHierarchyService.buildListingEventJson(
        eventId, AssetHierarchyService.LISTING_PUBLISHED_EVENT, tenantId, unit, profile, now);
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "Listing",
        Long.toString(resourceUnitId), (int) dataVersion,
        AssetHierarchyService.LISTING_PUBLISHED_EVENT, "1.0", payload);
    try {
      outboxStore.enqueue(conn, internalContextProvider.context(), "alop-asset", evt);
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to enqueue listing published outbox event for media sync", ex);
    }
  }

  private void syncProfileSnapshot(
      AssetMediaMapper mapper, long tenantId, long resourceUnitId, LocalDateTime now) {
    List<ResourceMediaRowEntity> active = mapper.listResourceMedia(tenantId, resourceUnitId);
    if (active.isEmpty()) {
      mapper.updateListingProfileMediaSnapshot(tenantId, resourceUnitId, null, null, "[]", now);
      return;
    }
    ResourceMediaRowEntity cover = active.stream()
        .filter(r -> Boolean.TRUE.equals(r.getIsCover()))
        .findFirst()
        .orElse(active.get(0));
    List<GallerySnapshotItem> snapshot = active.stream()
        .map(r -> new GallerySnapshotItem(
            r.getFileId(), r.getPublicUrl(), r.getThumbUrl(),
            r.getMediaType(), r.getRoomTag(), r.getCaption(),
            r.getSortOrder() == null ? 0 : r.getSortOrder()))
        .toList();
    String json = "[]";
    try {
      json = MAPPER.writeValueAsString(snapshot);
    } catch (Exception ignored) {
      // Keep empty JSON array rather than rolling back media state on unexpected serialization error.
    }
    mapper.updateListingProfileMediaSnapshot(tenantId, resourceUnitId, cover.getFileId(), cover.getPublicUrl(), json, now);
  }

  private static MediaItemView toView(ResourceMediaRowEntity r) {
    return new MediaItemView(
        r.getId(), r.getResourceUnitId(), r.getFileId(), r.getMediaType(), r.getRoomTag(),
        r.getPublicUrl(), r.getThumbUrl(), Boolean.TRUE.equals(r.getIsCover()),
        r.getSortOrder() == null ? 0 : r.getSortOrder(), r.getCaption(), null, false);
  }

  private static MediaItemView toView(ListingMediaRowEntity r) {
    return new MediaItemView(
        r.getId(), r.getResourceUnitId(), r.getFileId(), r.getMediaType(), r.getRoomTag(),
        r.getPublicUrl(), r.getThumbUrl(), Boolean.TRUE.equals(r.getIsCover()),
        r.getSortOrder() == null ? 0 : r.getSortOrder(), r.getCaption(), r.getChannel(),
        Boolean.TRUE.equals(r.getWatermarked()));
  }

  private static String normalizeMediaType(String v) {
    String norm = v == null ? "IMAGE" : v.trim().toUpperCase(Locale.ROOT);
    return ALLOWED_MEDIA_TYPES.contains(norm) ? norm : "IMAGE";
  }

  private static String normalizeRoomTag(String v) {
    String norm = v == null ? "LIVING" : v.trim().toUpperCase(Locale.ROOT);
    return ALLOWED_ROOM_TAGS.contains(norm) ? norm : "LIVING";
  }

  private static String normalizeChannel(String v) {
    String norm = v == null ? "MINIAPP" : v.trim().toUpperCase(Locale.ROOT);
    return ALLOWED_CHANNELS.contains(norm) ? norm : "MINIAPP";
  }

  private static String trimOrNull(String v) {
    if (v == null) return null;
    String t = v.trim();
    return t.isEmpty() ? null : t;
  }
}
