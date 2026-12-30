package cc.ivera.alop.notification.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationDeliveryAttemptRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationDeliveryRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationPreferenceRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationProviderConfigRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationRuleRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationTemplateRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.HexFormat;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS Notification management, rendering, delivery retry, preference,
 * and provider callback service (notification.yaml).
 */
public class NotificationManagementService {

  public static final ErrorDefinition NOTIFICATION_NOT_FOUND =
      new ErrorDefinition("NOTIFICATION_RESOURCE_NOT_FOUND", 404, false, "Notification resource not found");
  public static final ErrorDefinition TEMPLATE_VARIABLE_MISSING =
      new ErrorDefinition("NOTIFICATION_TEMPLATE_VARIABLE_MISSING", 409, false,
          "Notification template is missing required variables");
  private static final Pattern TEMPLATE_VARIABLE = Pattern.compile("\\$\\{([^}]+)}|\\{\\{([^}]+)}}");
  private static final Set<String> CHANNELS = Set.of("IN_APP", "SMS", "EMAIL");
  private static final Set<String> PROVIDER_CHANNELS = Set.of("SMS", "EMAIL");
  private static final Set<String> CATEGORIES = Set.of("MARKETING", "TRANSACTIONAL", "LEGAL", "OPERATIONAL");
  private static final Set<String> FALLBACK_POLICIES = Set.of(
      "NONE", "SMS_THEN_EMAIL", "EMAIL_THEN_SMS", "PARALLEL_SMS_EMAIL");

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(27);

  public NotificationManagementService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public NotificationManagementService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(NotificationMapper.class),
            List.of("mapper/NotificationMapper.xml")),
        idGenerator,
        clock);
  }

  public NotificationManagementService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record RuleView(
      long id, long tenantId, String ruleCode, String businessEventType, String category,
      String recipientStrategy, String channelJson, String fallbackPolicy, String quietHourPolicy,
      int priority, String status, int version) {}

  public record TemplateView(
      long id, long tenantId, String templateCode, String channel, String category,
      int versionNo, String subjectTemplate, String bodyTemplate, String status) {}

  public record ProviderConfigView(
      long id, long tenantId, String channel, String providerMode, String providerCode,
      String senderIdentity, String credentialRefMasked, String status, int version) {}

  public record DeliveryView(
      long id, long tenantId, long notificationMessageId, String channel, String templateCode,
      int templateVersion, String providerCode, String providerMessageId, String status,
      int retryCount, int version) {}

  public record PreferenceView(
      long tenantId, String subjectType, long subjectId, boolean marketingEmailEnabled,
      boolean marketingSmsEnabled, boolean transactionalEmailEnabled,
      boolean transactionalSmsEnabled, String preferredChannel, int version) {}

  public List<RuleView> listRules(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<NotificationRuleRowEntity> rows = session.getMapper(NotificationMapper.class).listRules(tenantId);
      List<RuleView> list = new ArrayList<>(rows.size());
      for (NotificationRuleRowEntity r : rows) {
        list.add(new RuleView(
            r.getId(), r.getTenantId(), r.getRuleCode(),
            r.getBusinessEventType(), r.getCategory(),
            r.getRecipientStrategy(), r.getChannelJson(),
            r.getFallbackPolicy(), r.getQuietHourPolicy(),
            r.getPriority() == null ? 0 : r.getPriority(), r.getStatus(),
            r.getVersion() == null ? 0 : r.getVersion()));
      }
      return list;
    }
  }

  public RuleView createRule(
      long tenantId, String ruleCode, String businessEventType, String category,
      String recipientStrategy, List<String> channels, String fallbackPolicy,
      Integer priority, String quietHourPolicy) throws SQLException {
    if (tenantId <= 0 || isBlank(ruleCode) || isBlank(businessEventType) || isBlank(category)
        || isBlank(recipientStrategy) || channels == null || channels.isEmpty()) {
      throw new IllegalArgumentException("Missing required notification rule fields");
    }
    String normCategory = category.trim().toUpperCase(Locale.ROOT);
    if (!CATEGORIES.contains(normCategory)) {
      throw new IllegalArgumentException("Unsupported notification category");
    }
    List<String> normChannels = channels.stream()
        .map(value -> value == null ? "" : value.trim().toUpperCase(Locale.ROOT))
        .toList();
    if (normChannels.stream().anyMatch(value -> !CHANNELS.contains(value))
        || normChannels.size() != new HashSet<>(normChannels).size()) {
      throw new IllegalArgumentException("Unsupported or duplicate notification channel");
    }
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    long id = idGenerator.getAsLong();
    String channelJson = "[" + normChannels.stream()
        .map(c -> "\"" + c + "\"")
        .collect(Collectors.joining(",")) + "]";
    String fallback = (fallbackPolicy == null || fallbackPolicy.isBlank()) ? "NONE" : fallbackPolicy.trim().toUpperCase();
    if (!FALLBACK_POLICIES.contains(fallback)) {
      throw new IllegalArgumentException("Unsupported notification fallback policy");
    }
    String quiet = (quietHourPolicy == null || quietHourPolicy.isBlank()) ? "DEFAULT" : quietHourPolicy.trim();
    int prio = priority != null ? priority : 100;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(NotificationMapper.class).insertRule(
          id, tenantId, ruleCode.trim(), businessEventType.trim(), normCategory,
          recipientStrategy.trim(), channelJson, fallback, quiet, prio, now, now);
    }
    return new RuleView(
        id, tenantId, ruleCode.trim(), businessEventType.trim(), normCategory,
        recipientStrategy.trim(), channelJson, fallback, quiet, prio, "ACTIVE", 0);
  }

  public TemplateView createTemplate(
      long tenantId, String templateCode, String channel, String category,
      String subjectTemplate, String bodyTemplate, String plainTextTemplate, String providerTemplateRef)
      throws SQLException {
    if (tenantId <= 0 || isBlank(templateCode) || isBlank(channel) || isBlank(category)
        || isBlank(bodyTemplate)) {
      throw new IllegalArgumentException("templateCode, channel, category, bodyTemplate are required");
    }
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    String code = templateCode.trim();
    String normChannel = channel.trim().toUpperCase();
    String normCategory = category.trim().toUpperCase();
    if (!CHANNELS.contains(normChannel) || !CATEGORIES.contains(normCategory)) {
      throw new IllegalArgumentException("Unsupported notification template channel or category");
    }
    for (int attempt = 0; attempt < 3; attempt++) {
      long id = idGenerator.getAsLong();
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        try {
          NotificationMapper mapper = session.getMapper(NotificationMapper.class);
          int nextVer = mapper.nextTemplateVersion(tenantId, code, normChannel);
          mapper.insertTemplate(
              id, tenantId, code, normChannel, normCategory, nextVer,
              subjectTemplate, bodyTemplate, plainTextTemplate, providerTemplateRef, now);
          session.commit();
          return new TemplateView(
              id, tenantId, code, normChannel, normCategory, nextVer, subjectTemplate, bodyTemplate, "ACTIVE");
        } catch (RuntimeException ex) {
          session.rollback();
          if (isDuplicateKey(ex) && attempt < 2) {
            continue;
          }
          if (isDuplicateKey(ex)) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          throw ex;
        }
      }
    }
    throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
  }

  public Map<String, Object> previewTemplate(
      long tenantId, String templateCode, String channel, Map<String, Object> variables) throws SQLException {
    if (channel == null || channel.isBlank()) {
      throw new IllegalArgumentException("channel is required");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      NotificationTemplateRowEntity row = session.getMapper(NotificationMapper.class)
          .findLatestActiveTemplate(tenantId, templateCode.trim(), channel.trim().toUpperCase());
      if (row == null) {
        throw new BusinessException(NOTIFICATION_NOT_FOUND);
      }
      requireTemplateVariables(row.getSubjectTemplate(), variables);
      requireTemplateVariables(row.getBodyTemplate(), variables);
      String subject = render(row.getSubjectTemplate(), variables);
      String body = render(row.getBodyTemplate(), variables);
      return Map.of(
          "templateCode", templateCode.trim(),
          "channel", channel.trim().toUpperCase(),
          "versionNo", row.getVersionNo() == null ? 0 : row.getVersionNo(),
          "renderedSubject", subject != null ? subject : "",
          "renderedBody", body != null ? body : "");
    }
  }

  public List<ProviderConfigView> listProviderConfigs(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<NotificationProviderConfigRowEntity> rows = session.getMapper(NotificationMapper.class).listProviderConfigs(tenantId);
      List<ProviderConfigView> list = new ArrayList<>(rows.size());
      for (NotificationProviderConfigRowEntity r : rows) {
        list.add(new ProviderConfigView(
            r.getId(), r.getTenantId(), r.getChannel(),
            r.getProviderMode(), r.getProviderCode(),
            r.getSenderIdentity(), maskSecret(r.getCredentialRef()),
            r.getStatus(), r.getVersion() == null ? 0 : r.getVersion()));
      }
      return list;
    }
  }

  public ProviderConfigView createProviderConfig(
      long tenantId, String channel, String providerMode, String providerCode,
      String senderIdentity, String credentialRef, String callbackSecretRef) throws SQLException {
    if (tenantId <= 0 || isBlank(channel) || isBlank(providerMode) || isBlank(providerCode)
        || isBlank(credentialRef)) {
      throw new IllegalArgumentException("channel, providerMode, providerCode, credentialRef are required");
    }
    String normChannel = channel.trim().toUpperCase(Locale.ROOT);
    String normMode = providerMode.trim().toUpperCase(Locale.ROOT);
    if (!PROVIDER_CHANNELS.contains(normChannel)
        || (!"PLATFORM_PROVIDER".equals(normMode) && !"TENANT_PROVIDER".equals(normMode))
        || !credentialRef.trim().startsWith("secret://")
        || credentialRef.trim().startsWith("secret://CHANGE_ME")) {
      throw new IllegalArgumentException("Invalid notification provider configuration");
    }
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(NotificationMapper.class).insertProviderConfig(
          id, tenantId, normChannel, normMode,
          providerCode.trim(), senderIdentity, credentialRef.trim(), callbackSecretRef, now, now);
    }
    return new ProviderConfigView(
        id, tenantId, normChannel, normMode,
        providerCode.trim(), senderIdentity, maskSecret(credentialRef), "ACTIVE", 0);
  }

  public List<DeliveryView> listDeliveries(
      long tenantId, String status, String channel, String businessType, Long businessId) throws SQLException {
    String normStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    String normChannel = (channel != null && !channel.isBlank()) ? channel.trim().toUpperCase() : null;
    String normBusinessType = (businessType != null && !businessType.isBlank()) ? businessType.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<NotificationDeliveryRowEntity> rows = session.getMapper(NotificationMapper.class)
          .listDeliveries(tenantId, normStatus, normChannel, normBusinessType, businessId);
      List<DeliveryView> list = new ArrayList<>(rows.size());
      for (NotificationDeliveryRowEntity r : rows) {
        list.add(new DeliveryView(
            r.getId(), r.getTenantId(), r.getNotificationMessageId(),
            r.getChannel(), r.getTemplateCode(),
            r.getTemplateVersion() == null ? 0 : r.getTemplateVersion(),
            r.getProviderCode(), r.getProviderMessageId(),
            r.getStatus(), r.getRetryCount() == null ? 0 : r.getRetryCount(),
            r.getVersion() == null ? 0 : r.getVersion()));
      }
      return list;
    }
  }

  public DeliveryView retryDelivery(long tenantId, long deliveryId) throws SQLException {
    return retryDelivery(tenantId, deliveryId,
        "legacy-" + tenantId + "-" + deliveryId + "-" + idGenerator.getAsLong());
  }

  public DeliveryView retryDelivery(long tenantId, long deliveryId, String idempotencyKey) throws SQLException {
    if (tenantId <= 0 || idempotencyKey == null || idempotencyKey.isBlank()
        || idempotencyKey.length() < 8 || idempotencyKey.length() > 128) {
      throw new IllegalArgumentException("Idempotency-Key must be 8-128 characters");
    }
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    String providerRequestNo = retryRequestNo(tenantId, idempotencyKey);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        NotificationMapper mapper = session.getMapper(NotificationMapper.class);
        NotificationDeliveryAttemptRowEntity previous =
            mapper.findDeliveryAttemptByRequestNo(tenantId, providerRequestNo);
        if (previous != null) {
          session.commit();
          committed = true;
          if (previous.getDeliveryId() != deliveryId) {
            throw new BusinessException(CommonErrors.IDEMPOTENCY_KEY_CONFLICT);
          }
          return findDeliveryByIdOrThrow(tenantId, deliveryId);
        }
        NotificationDeliveryRowEntity row = mapper.findDeliveryForRetry(tenantId, deliveryId);
        if (row == null) {
          throw new BusinessException(NOTIFICATION_NOT_FOUND);
        }
        String status = row.getStatus();
        int retryCount = row.getRetryCount() == null ? 0 : row.getRetryCount();
        int version = row.getVersion() == null ? 0 : row.getVersion();
        if (!"FAILED".equals(status) && !"RETRYABLE".equals(status) && !"PENDING".equals(status)) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (mapper.markDeliveryRetryQueued(tenantId, deliveryId, version, now, now) != 1) {
          session.rollback();
          DeliveryView replayed = replayRetryIfRecorded(tenantId, deliveryId, providerRequestNo);
          if (replayed != null) {
            return replayed;
          }
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        long attId = idGenerator.getAsLong();
        try {
          mapper.insertDeliveryAttempt(attId, tenantId, deliveryId, retryCount + 1, providerRequestNo, now);
        } catch (RuntimeException dupEx) {
          if (isDuplicateKey(dupEx)) {
            session.rollback();
            DeliveryView replayed = replayRetryIfRecorded(tenantId, deliveryId, providerRequestNo);
            if (replayed != null) {
              return replayed;
            }
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          throw dupEx;
        }
        session.commit();
        committed = true;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
    return findDeliveryByIdOrThrow(tenantId, deliveryId);
  }

  private DeliveryView findDeliveryByIdOrThrow(long tenantId, long deliveryId) throws SQLException {
    return listDeliveries(tenantId, null, null, null, null).stream()
        .filter(d -> d.id() == deliveryId)
        .findFirst()
        .orElseThrow(() -> new BusinessException(NOTIFICATION_NOT_FOUND));
  }

  private DeliveryView replayRetryIfRecorded(long tenantId, long deliveryId, String providerRequestNo)
      throws SQLException {
    try (SqlSession reload = sqlSessionFactory.openSession(true)) {
      NotificationDeliveryAttemptRowEntity raced = reload.getMapper(NotificationMapper.class)
          .findDeliveryAttemptByRequestNo(tenantId, providerRequestNo);
      if (raced != null) {
        if (raced.getDeliveryId() != deliveryId) {
          throw new BusinessException(CommonErrors.IDEMPOTENCY_KEY_CONFLICT);
        }
        return findDeliveryByIdOrThrow(tenantId, deliveryId);
      }
    }
    return null;
  }

  private static String retryRequestNo(long tenantId, String idempotencyKey) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest((tenantId + ":" + idempotencyKey).getBytes(StandardCharsets.UTF_8));
      return "NRETRY-" + HexFormat.of().formatHex(digest);
    } catch (Exception ex) {
      throw new IllegalStateException("Unable to derive retry request number", ex);
    }
  }

  public PreferenceView getPreference(long tenantId, String subjectType, long subjectId) throws SQLException {
    String normType = subjectType.trim().toUpperCase();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      NotificationPreferenceRowEntity row = session.getMapper(NotificationMapper.class)
          .findPreference(tenantId, normType, subjectId);
      if (row == null) {
        return new PreferenceView(tenantId, normType, subjectId, true, true, true, true, "EMAIL", 0);
      }
      return new PreferenceView(
          tenantId, normType, subjectId,
          Boolean.TRUE.equals(row.getMarketingEmailEnabled()),
          Boolean.TRUE.equals(row.getMarketingSmsEnabled()),
          Boolean.TRUE.equals(row.getTransactionalEmailEnabled()),
          Boolean.TRUE.equals(row.getTransactionalSmsEnabled()),
          row.getPreferredChannel(),
          row.getVersion() == null ? 0 : row.getVersion());
    }
  }

  public PreferenceView upsertPreference(
      long tenantId, String subjectType, long subjectId,
      Boolean marketingEmail, Boolean marketingSms, Boolean transactionalEmail, Boolean transactionalSms,
      String preferredChannel) throws SQLException {
    String normType = subjectType.trim().toUpperCase();
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    boolean mEmail = marketingEmail == null || marketingEmail;
    boolean mSms = marketingSms == null || marketingSms;
    boolean tEmail = transactionalEmail == null || transactionalEmail;
    boolean tSms = transactionalSms == null || transactionalSms;
    String prefChan = preferredChannel != null ? preferredChannel.trim().toUpperCase() : "EMAIL";

    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      NotificationMapper mapper = session.getMapper(NotificationMapper.class);
      Integer existingVer = mapper.findPreferenceVersion(tenantId, normType, subjectId);
      if (existingVer == null) {
        try {
          mapper.insertPreference(
              idGenerator.getAsLong(), tenantId, normType, subjectId,
              mEmail ? 1 : 0, mSms ? 1 : 0, tEmail ? 1 : 0, tSms ? 1 : 0, prefChan, now);
        } catch (RuntimeException dupEx) {
          if (isDuplicateKey(dupEx)) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          throw dupEx;
        }
        return new PreferenceView(tenantId, normType, subjectId, mEmail, mSms, tEmail, tSms, prefChan, 0);
      }
      if (mapper.updatePreference(
          tenantId, normType, subjectId, existingVer,
          mEmail ? 1 : 0, mSms ? 1 : 0, tEmail ? 1 : 0, tSms ? 1 : 0, prefChan, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return new PreferenceView(tenantId, normType, subjectId, mEmail, mSms, tEmail, tSms, prefChan, existingVer + 1);
    }
  }

  public Map<String, Object> processProviderCallback(
      String channel, String providerCode, String providerMessageId, String eventStatus) throws SQLException {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    String normChannel = channel.trim().toUpperCase();
    String targetStatus = eventStatus != null && eventStatus.equalsIgnoreCase("BOUNCE")
        ? "BOUNCED"
        : (eventStatus != null && eventStatus.equalsIgnoreCase("FAILED") ? "FAILED" : "DELIVERED");
    int updated = 0;
    if (providerMessageId != null && !providerMessageId.isBlank()) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        NotificationMapper mapper = session.getMapper(NotificationMapper.class);
        Long tenantId = mapper.findActiveProviderTenantId(normChannel, providerCode);
        if (tenantId == null) {
          throw new IllegalArgumentException("Active notification provider is not configured");
        }
        // Provider identity resolves the tenant. Payload tenant fields are never trusted.
        updated = mapper.updateDeliveryFromCallback(
            targetStatus,
            "DELIVERED".equals(targetStatus) ? now : null,
            now,
            tenantId,
            normChannel,
            providerCode,
            providerMessageId.trim());
      }
    }
    return Map.of(
        "ack", "OK",
        "channel", normChannel,
        "providerCode", providerCode,
        "status", targetStatus,
        "updated", updated > 0);
  }

  private static String render(String template, Map<String, Object> vars) {
    if (template == null || vars == null || vars.isEmpty()) return template;
    String out = template;
    for (Map.Entry<String, Object> e : vars.entrySet()) {
      String val = e.getValue() != null ? String.valueOf(e.getValue()) : "";
      out = out.replace("${" + e.getKey() + "}", val).replace("{{" + e.getKey() + "}}", val);
    }
    return out;
  }

  private static void requireTemplateVariables(String template, Map<String, Object> variables) {
    if (template == null || template.isEmpty()) {
      return;
    }
    Matcher matcher = TEMPLATE_VARIABLE.matcher(template);
    while (matcher.find()) {
      String name = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
      if (variables == null || !variables.containsKey(name) || variables.get(name) == null) {
        throw new BusinessException(TEMPLATE_VARIABLE_MISSING);
      }
    }
  }

  private static String maskSecret(String secret) {
    if (secret == null || secret.isBlank()) return "****";
    if (secret.length() <= 6) return "****";
    return secret.substring(0, 3) + "****" + secret.substring(secret.length() - 3);
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  private static boolean isDuplicateKey(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        String state = sqlEx.getSQLState();
        int code = sqlEx.getErrorCode();
        if ("23000".equals(state) || "23505".equals(state) || code == 1062 || code == 23505) {
          return true;
        }
      }
      String msg = cur.getMessage();
      if (msg != null && (msg.contains("Duplicate entry") || msg.contains("Unique index")
          || msg.contains("UNIQUE constraint") || msg.contains("23505"))) {
        return true;
      }
      cur = cur.getCause();
    }
    return false;
  }
}
