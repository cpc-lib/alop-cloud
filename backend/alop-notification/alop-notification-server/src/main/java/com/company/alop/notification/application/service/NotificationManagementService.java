package com.company.alop.notification.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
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
      List<Map<String, Object>> rows = session.getMapper(NotificationMapper.class).listRules(tenantId);
      List<RuleView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(new RuleView(
            toLong(col(r, "id")), toLong(col(r, "tenant_id")), toStr(col(r, "rule_code")),
            toStr(col(r, "business_event_type")), toStr(col(r, "category")),
            toStr(col(r, "recipient_strategy")), toStr(col(r, "channel_json")),
            toStr(col(r, "fallback_policy")), toStr(col(r, "quiet_hour_policy")),
            toInt(col(r, "priority")), toStr(col(r, "status")), toInt(col(r, "version"))));
      }
      return list;
    }
  }

  public RuleView createRule(
      long tenantId, String ruleCode, String businessEventType, String category,
      String recipientStrategy, List<String> channels, String fallbackPolicy,
      Integer priority, String quietHourPolicy) throws SQLException {
    if (ruleCode == null || businessEventType == null || category == null
        || recipientStrategy == null || channels == null || channels.isEmpty()) {
      throw new IllegalArgumentException("Missing required notification rule fields");
    }
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    long id = idGenerator.getAsLong();
    String channelJson = "[" + channels.stream()
        .map(c -> "\"" + c.trim().toUpperCase() + "\"")
        .collect(Collectors.joining(",")) + "]";
    String fallback = (fallbackPolicy == null || fallbackPolicy.isBlank()) ? "NONE" : fallbackPolicy.trim().toUpperCase();
    String quiet = (quietHourPolicy == null || quietHourPolicy.isBlank()) ? "DEFAULT" : quietHourPolicy.trim();
    int prio = priority != null ? priority : 100;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(NotificationMapper.class).insertRule(
          id, tenantId, ruleCode.trim(), businessEventType.trim(), category.trim().toUpperCase(),
          recipientStrategy.trim(), channelJson, fallback, quiet, prio, now, now);
    }
    return new RuleView(
        id, tenantId, ruleCode.trim(), businessEventType.trim(), category.trim().toUpperCase(),
        recipientStrategy.trim(), channelJson, fallback, quiet, prio, "ACTIVE", 0);
  }

  public TemplateView createTemplate(
      long tenantId, String templateCode, String channel, String category,
      String subjectTemplate, String bodyTemplate, String plainTextTemplate, String providerTemplateRef)
      throws SQLException {
    if (templateCode == null || channel == null || category == null || bodyTemplate == null) {
      throw new IllegalArgumentException("templateCode, channel, category, bodyTemplate are required");
    }
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    long id = idGenerator.getAsLong();
    String code = templateCode.trim();
    String normChannel = channel.trim().toUpperCase();
    String normCategory = category.trim().toUpperCase();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      NotificationMapper mapper = session.getMapper(NotificationMapper.class);
      int nextVer = mapper.nextTemplateVersion(tenantId, code, normChannel);
      mapper.insertTemplate(
          id, tenantId, code, normChannel, normCategory, nextVer,
          subjectTemplate, bodyTemplate, plainTextTemplate, providerTemplateRef, now);
      return new TemplateView(
          id, tenantId, code, normChannel, normCategory, nextVer, subjectTemplate, bodyTemplate, "ACTIVE");
    }
  }

  public Map<String, Object> previewTemplate(
      long tenantId, String templateCode, String channel, Map<String, Object> variables) throws SQLException {
    if (channel == null || channel.isBlank()) {
      throw new IllegalArgumentException("channel is required");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(NotificationMapper.class)
          .findLatestActiveTemplate(tenantId, templateCode.trim(), channel.trim().toUpperCase());
      if (row == null) {
        throw new BusinessException(NOTIFICATION_NOT_FOUND);
      }
      String subject = render(toStr(col(row, "subject_template")), variables);
      String body = render(toStr(col(row, "body_template")), variables);
      return Map.of(
          "templateCode", templateCode.trim(),
          "channel", channel.trim().toUpperCase(),
          "versionNo", toInt(col(row, "version_no")),
          "renderedSubject", subject != null ? subject : "",
          "renderedBody", body != null ? body : "");
    }
  }

  public List<ProviderConfigView> listProviderConfigs(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(NotificationMapper.class).listProviderConfigs(tenantId);
      List<ProviderConfigView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(new ProviderConfigView(
            toLong(col(r, "id")), toLong(col(r, "tenant_id")), toStr(col(r, "channel")),
            toStr(col(r, "provider_mode")), toStr(col(r, "provider_code")),
            toStr(col(r, "sender_identity")), maskSecret(toStr(col(r, "credential_ref"))),
            toStr(col(r, "status")), toInt(col(r, "version"))));
      }
      return list;
    }
  }

  public ProviderConfigView createProviderConfig(
      long tenantId, String channel, String providerMode, String providerCode,
      String senderIdentity, String credentialRef, String callbackSecretRef) throws SQLException {
    if (channel == null || providerMode == null || providerCode == null || credentialRef == null) {
      throw new IllegalArgumentException("channel, providerMode, providerCode, credentialRef are required");
    }
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(NotificationMapper.class).insertProviderConfig(
          id, tenantId, channel.trim().toUpperCase(), providerMode.trim().toUpperCase(),
          providerCode.trim(), senderIdentity, credentialRef.trim(), callbackSecretRef, now, now);
    }
    return new ProviderConfigView(
        id, tenantId, channel.trim().toUpperCase(), providerMode.trim().toUpperCase(),
        providerCode.trim(), senderIdentity, maskSecret(credentialRef), "ACTIVE", 0);
  }

  public List<DeliveryView> listDeliveries(
      long tenantId, String status, String channel, String businessType, Long businessId) throws SQLException {
    String normStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    String normChannel = (channel != null && !channel.isBlank()) ? channel.trim().toUpperCase() : null;
    String normBusinessType = (businessType != null && !businessType.isBlank()) ? businessType.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(NotificationMapper.class)
          .listDeliveries(tenantId, normStatus, normChannel, normBusinessType, businessId);
      List<DeliveryView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(new DeliveryView(
            toLong(col(r, "id")), toLong(col(r, "tenant_id")), toLong(col(r, "notification_message_id")),
            toStr(col(r, "channel")), toStr(col(r, "template_code")), toInt(col(r, "template_version")),
            toStr(col(r, "provider_code")), toStr(col(r, "provider_message_id")),
            toStr(col(r, "status")), toInt(col(r, "retry_count")), toInt(col(r, "version"))));
      }
      return list;
    }
  }

  public DeliveryView retryDelivery(long tenantId, long deliveryId) throws SQLException {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      NotificationMapper mapper = session.getMapper(NotificationMapper.class);
      Map<String, Object> row = mapper.findDeliveryForRetry(tenantId, deliveryId);
      if (row == null) {
        throw new BusinessException(NOTIFICATION_NOT_FOUND);
      }
      String status = toStr(col(row, "status"));
      int retryCount = toInt(col(row, "retry_count"));
      int version = toInt(col(row, "version"));
      if (!"FAILED".equals(status) && !"RETRYABLE".equals(status) && !"PENDING".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      if (mapper.markDeliveryRetryQueued(tenantId, deliveryId, version, now, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      long attId = idGenerator.getAsLong();
      mapper.insertDeliveryAttempt(attId, tenantId, deliveryId, retryCount + 1, "NRETRY-" + attId, now);
    }
    return listDeliveries(tenantId, null, null, null, null).stream()
        .filter(d -> d.id() == deliveryId)
        .findFirst()
        .orElseThrow(() -> new BusinessException(NOTIFICATION_NOT_FOUND));
  }

  public PreferenceView getPreference(long tenantId, String subjectType, long subjectId) throws SQLException {
    String normType = subjectType.trim().toUpperCase();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(NotificationMapper.class)
          .findPreference(tenantId, normType, subjectId);
      if (row == null) {
        return new PreferenceView(tenantId, normType, subjectId, true, true, true, true, "EMAIL", 0);
      }
      return new PreferenceView(
          tenantId, normType, subjectId,
          toInt(col(row, "marketing_email_enabled")) == 1,
          toInt(col(row, "marketing_sms_enabled")) == 1,
          toInt(col(row, "transactional_email_enabled")) == 1,
          toInt(col(row, "transactional_sms_enabled")) == 1,
          toStr(col(row, "preferred_channel")),
          toInt(col(row, "version")));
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
        mapper.insertPreference(
            idGenerator.getAsLong(), tenantId, normType, subjectId,
            mEmail ? 1 : 0, mSms ? 1 : 0, tEmail ? 1 : 0, tSms ? 1 : 0, prefChan, now);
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
    String targetStatus = (eventStatus != null && (eventStatus.equalsIgnoreCase("BOUNCE")
        || eventStatus.equalsIgnoreCase("FAILED"))) ? "FAILED" : "DELIVERED";
    int updated = 0;
    if (providerMessageId != null && !providerMessageId.isBlank()) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        // Terminal-state CAS guard: once DELIVERED, late FAILED/BOUNCE or duplicate receipts cannot regress it.
        updated = session.getMapper(NotificationMapper.class).updateDeliveryFromCallback(
            targetStatus,
            "DELIVERED".equals(targetStatus) ? now : null,
            now,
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

  private static String maskSecret(String secret) {
    if (secret == null || secret.isBlank()) return "****";
    if (secret.length() <= 6) return "****";
    return secret.substring(0, 3) + "****" + secret.substring(secret.length() - 3);
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static int toInt(Object val) {
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }
}
