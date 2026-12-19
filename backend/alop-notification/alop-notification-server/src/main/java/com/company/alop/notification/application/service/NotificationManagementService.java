package com.company.alop.notification.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS Notification management, rendering, delivery retry, preference,
 * and provider callback service (notification.yaml).
 */
public class NotificationManagementService {

  public static final ErrorDefinition NOTIFICATION_NOT_FOUND =
      new ErrorDefinition("NOTIFICATION_RESOURCE_NOT_FOUND", 404, false, "Notification resource not found");

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(27);

  public NotificationManagementService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public NotificationManagementService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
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
    List<RuleView> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, rule_code, business_event_type, category, recipient_strategy, "
                 + "channel_json, fallback_policy, quiet_hour_policy, priority, status, version "
                 + "FROM notification_rule WHERE tenant_id = ? ORDER BY priority ASC, id DESC")) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new RuleView(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("rule_code"),
              rs.getString("business_event_type"), rs.getString("category"),
              rs.getString("recipient_strategy"), rs.getString("channel_json"),
              rs.getString("fallback_policy"), rs.getString("quiet_hour_policy"),
              rs.getInt("priority"), rs.getString("status"), rs.getInt("version")));
        }
      }
    }
    return list;
  }

  public RuleView createRule(
      long tenantId, String ruleCode, String businessEventType, String category,
      String recipientStrategy, List<String> channels, String fallbackPolicy,
      Integer priority, String quietHourPolicy) throws SQLException {
    if (ruleCode == null || businessEventType == null || category == null
        || recipientStrategy == null || channels == null || channels.isEmpty()) {
      throw new IllegalArgumentException("Missing required notification rule fields");
    }
    Instant now = clock.instant();
    long id = idGenerator.getAsLong();
    String channelJson = "[" + channels.stream()
        .map(c -> "\"" + c.trim().toUpperCase() + "\"")
        .collect(Collectors.joining(",")) + "]";
    String fallback = (fallbackPolicy == null || fallbackPolicy.isBlank()) ? "NONE" : fallbackPolicy.trim().toUpperCase();
    String quiet = (quietHourPolicy == null || quietHourPolicy.isBlank()) ? "DEFAULT" : quietHourPolicy.trim();
    int prio = priority != null ? priority : 100;
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO notification_rule (id, tenant_id, rule_code, business_event_type, category, "
                 + "recipient_strategy, channel_json, template_mapping_json, fallback_policy, quiet_hour_policy, "
                 + "priority, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, '{}', ?, ?, ?, 'ACTIVE', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, ruleCode.trim());
      ps.setString(4, businessEventType.trim());
      ps.setString(5, category.trim().toUpperCase());
      ps.setString(6, recipientStrategy.trim());
      ps.setString(7, channelJson);
      ps.setString(8, fallback);
      ps.setString(9, quiet);
      ps.setInt(10, prio);
      ps.setTimestamp(11, Timestamp.from(now));
      ps.setTimestamp(12, Timestamp.from(now));
      ps.executeUpdate();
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
    Instant now = clock.instant();
    long id = idGenerator.getAsLong();
    String code = templateCode.trim();
    String normChannel = channel.trim().toUpperCase();
    String normCategory = category.trim().toUpperCase();
    try (Connection conn = dataSource.getConnection()) {
      int nextVer = 1;
      try (PreparedStatement maxPs = conn.prepareStatement(
          "SELECT COALESCE(MAX(version_no), 0) + 1 FROM notification_template "
              + "WHERE tenant_id = ? AND template_code = ? AND channel = ?")) {
        maxPs.setLong(1, tenantId);
        maxPs.setString(2, code);
        maxPs.setString(3, normChannel);
        try (ResultSet rs = maxPs.executeQuery()) {
          if (rs.next()) nextVer = rs.getInt(1);
        }
      }
      try (PreparedStatement ins = conn.prepareStatement(
          "INSERT INTO notification_template (id, tenant_id, template_code, channel, category, version_no, "
              + "subject_template, body_template, plain_text_template, provider_template_ref, status, created_at) "
              + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?)")) {
        ins.setLong(1, id);
        ins.setLong(2, tenantId);
        ins.setString(3, code);
        ins.setString(4, normChannel);
        ins.setString(5, normCategory);
        ins.setInt(6, nextVer);
        ins.setString(7, subjectTemplate);
        ins.setString(8, bodyTemplate);
        ins.setString(9, plainTextTemplate);
        ins.setString(10, providerTemplateRef);
        ins.setTimestamp(11, Timestamp.from(now));
        ins.executeUpdate();
      }
      return new TemplateView(
          id, tenantId, code, normChannel, normCategory, nextVer, subjectTemplate, bodyTemplate, "ACTIVE");
    }
  }

  public Map<String, Object> previewTemplate(
      long tenantId, String templateCode, String channel, Map<String, Object> variables) throws SQLException {
    if (channel == null || channel.isBlank()) {
      throw new IllegalArgumentException("channel is required");
    }
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT subject_template, body_template, version_no FROM notification_template "
                 + "WHERE tenant_id = ? AND template_code = ? AND channel = ? AND status = 'ACTIVE' "
                 + "ORDER BY version_no DESC LIMIT 1")) {
      ps.setLong(1, tenantId);
      ps.setString(2, templateCode.trim());
      ps.setString(3, channel.trim().toUpperCase());
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(NOTIFICATION_NOT_FOUND);
        }
        String subject = render(rs.getString("subject_template"), variables);
        String body = render(rs.getString("body_template"), variables);
        return Map.of(
            "templateCode", templateCode.trim(),
            "channel", channel.trim().toUpperCase(),
            "versionNo", rs.getInt("version_no"),
            "renderedSubject", subject != null ? subject : "",
            "renderedBody", body != null ? body : "");
      }
    }
  }

  public List<ProviderConfigView> listProviderConfigs(long tenantId) throws SQLException {
    List<ProviderConfigView> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, channel, provider_mode, provider_code, sender_identity, "
                 + "credential_ref, status, version FROM notification_provider_config "
                 + "WHERE tenant_id = ? ORDER BY id DESC")) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new ProviderConfigView(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("channel"),
              rs.getString("provider_mode"), rs.getString("provider_code"),
              rs.getString("sender_identity"), maskSecret(rs.getString("credential_ref")),
              rs.getString("status"), rs.getInt("version")));
        }
      }
    }
    return list;
  }

  public ProviderConfigView createProviderConfig(
      long tenantId, String channel, String providerMode, String providerCode,
      String senderIdentity, String credentialRef, String callbackSecretRef) throws SQLException {
    if (channel == null || providerMode == null || providerCode == null || credentialRef == null) {
      throw new IllegalArgumentException("channel, providerMode, providerCode, credentialRef are required");
    }
    Instant now = clock.instant();
    long id = idGenerator.getAsLong();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO notification_provider_config (id, tenant_id, channel, provider_mode, provider_code, "
                 + "sender_identity, credential_ref, callback_secret_ref, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, channel.trim().toUpperCase());
      ps.setString(4, providerMode.trim().toUpperCase());
      ps.setString(5, providerCode.trim());
      ps.setString(6, senderIdentity);
      ps.setString(7, credentialRef.trim());
      ps.setString(8, callbackSecretRef);
      ps.setTimestamp(9, Timestamp.from(now));
      ps.setTimestamp(10, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new ProviderConfigView(
        id, tenantId, channel.trim().toUpperCase(), providerMode.trim().toUpperCase(),
        providerCode.trim(), senderIdentity, maskSecret(credentialRef), "ACTIVE", 0);
  }

  public List<DeliveryView> listDeliveries(
      long tenantId, String status, String channel, String businessType, Long businessId) throws SQLException {
    StringBuilder sql = new StringBuilder(
        "SELECT d.id, d.tenant_id, d.notification_message_id, d.channel, d.template_code, "
            + "d.template_version, d.provider_code, d.provider_message_id, d.status, d.retry_count, d.version "
            + "FROM notification_delivery d "
            + "LEFT JOIN notification_message m ON d.notification_message_id = m.id AND d.tenant_id = m.tenant_id "
            + "WHERE d.tenant_id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (status != null && !status.isBlank()) {
      sql.append(" AND d.status = ?");
      params.add(status.trim());
    }
    if (channel != null && !channel.isBlank()) {
      sql.append(" AND d.channel = ?");
      params.add(channel.trim().toUpperCase());
    }
    if (businessType != null && !businessType.isBlank()) {
      sql.append(" AND m.business_type = ?");
      params.add(businessType.trim());
    }
    if (businessId != null) {
      sql.append(" AND m.business_id = ?");
      params.add(businessId);
    }
    sql.append(" ORDER BY d.id DESC");
    List<DeliveryView> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new DeliveryView(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("notification_message_id"),
              rs.getString("channel"), rs.getString("template_code"), rs.getInt("template_version"),
              rs.getString("provider_code"), rs.getString("provider_message_id"),
              rs.getString("status"), rs.getInt("retry_count"), rs.getInt("version")));
        }
      }
    }
    return list;
  }

  public DeliveryView retryDelivery(long tenantId, long deliveryId) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      String status;
      int retryCount;
      int version;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT status, retry_count, version FROM notification_delivery WHERE tenant_id = ? AND id = ?")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, deliveryId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) throw new BusinessException(NOTIFICATION_NOT_FOUND);
          status = rs.getString("status");
          retryCount = rs.getInt("retry_count");
          version = rs.getInt("version");
        }
      }
      if (!"FAILED".equals(status) && !"RETRYABLE".equals(status) && !"PENDING".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE notification_delivery SET status = 'RETRY_QUEUED', retry_count = retry_count + 1, "
              + "next_retry_at = ?, updated_at = ?, version = version + 1 "
              + "WHERE tenant_id = ? AND id = ? AND version = ?")) {
        upd.setTimestamp(1, Timestamp.from(now));
        upd.setTimestamp(2, Timestamp.from(now));
        upd.setLong(3, tenantId);
        upd.setLong(4, deliveryId);
        upd.setInt(5, version);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      try (PreparedStatement att = conn.prepareStatement(
          "INSERT INTO notification_delivery_attempt (id, tenant_id, delivery_id, attempt_no, "
              + "provider_request_no, result_type, attempted_at) VALUES (?, ?, ?, ?, ?, 'RETRY_QUEUED', ?)")) {
        long attId = idGenerator.getAsLong();
        att.setLong(1, attId);
        att.setLong(2, tenantId);
        att.setLong(3, deliveryId);
        att.setInt(4, retryCount + 1);
        att.setString(5, "NRETRY-" + attId);
        att.setTimestamp(6, Timestamp.from(now));
        att.executeUpdate();
      }
      return listDeliveries(tenantId, null, null, null, null).stream()
          .filter(d -> d.id() == deliveryId)
          .findFirst()
          .orElseThrow(() -> new BusinessException(NOTIFICATION_NOT_FOUND));
    }
  }

  public PreferenceView getPreference(long tenantId, String subjectType, long subjectId) throws SQLException {
    String normType = subjectType.trim().toUpperCase();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT marketing_email_enabled, marketing_sms_enabled, transactional_email_enabled, "
                 + "transactional_sms_enabled, preferred_channel, version FROM notification_recipient_preference "
                 + "WHERE tenant_id = ? AND subject_type = ? AND subject_id = ?")) {
      ps.setLong(1, tenantId);
      ps.setString(2, normType);
      ps.setLong(3, subjectId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return new PreferenceView(tenantId, normType, subjectId, true, true, true, true, "EMAIL", 0);
        }
        return new PreferenceView(
            tenantId, normType, subjectId,
            rs.getInt("marketing_email_enabled") == 1,
            rs.getInt("marketing_sms_enabled") == 1,
            rs.getInt("transactional_email_enabled") == 1,
            rs.getInt("transactional_sms_enabled") == 1,
            rs.getString("preferred_channel"),
            rs.getInt("version"));
      }
    }
  }

  public PreferenceView upsertPreference(
      long tenantId, String subjectType, long subjectId,
      Boolean marketingEmail, Boolean marketingSms, Boolean transactionalEmail, Boolean transactionalSms,
      String preferredChannel) throws SQLException {
    String normType = subjectType.trim().toUpperCase();
    Instant now = clock.instant();
    boolean mEmail = marketingEmail == null || marketingEmail;
    boolean mSms = marketingSms == null || marketingSms;
    boolean tEmail = transactionalEmail == null || transactionalEmail;
    boolean tSms = transactionalSms == null || transactionalSms;
    String prefChan = preferredChannel != null ? preferredChannel.trim().toUpperCase() : "EMAIL";

    try (Connection conn = dataSource.getConnection()) {
      Integer existingVer = null;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT version FROM notification_recipient_preference "
              + "WHERE tenant_id = ? AND subject_type = ? AND subject_id = ?")) {
        sel.setLong(1, tenantId);
        sel.setString(2, normType);
        sel.setLong(3, subjectId);
        try (ResultSet rs = sel.executeQuery()) {
          if (rs.next()) existingVer = rs.getInt("version");
        }
      }
      if (existingVer == null) {
        try (PreparedStatement ins = conn.prepareStatement(
            "INSERT INTO notification_recipient_preference (id, tenant_id, subject_type, subject_id, "
                + "marketing_email_enabled, marketing_sms_enabled, transactional_email_enabled, "
                + "transactional_sms_enabled, preferred_channel, version, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)")) {
          ins.setLong(1, idGenerator.getAsLong());
          ins.setLong(2, tenantId);
          ins.setString(3, normType);
          ins.setLong(4, subjectId);
          ins.setInt(5, mEmail ? 1 : 0);
          ins.setInt(6, mSms ? 1 : 0);
          ins.setInt(7, tEmail ? 1 : 0);
          ins.setInt(8, tSms ? 1 : 0);
          ins.setString(9, prefChan);
          ins.setTimestamp(10, Timestamp.from(now));
          ins.executeUpdate();
        }
        return new PreferenceView(tenantId, normType, subjectId, mEmail, mSms, tEmail, tSms, prefChan, 0);
      } else {
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE notification_recipient_preference SET marketing_email_enabled = ?, marketing_sms_enabled = ?, "
                + "transactional_email_enabled = ?, transactional_sms_enabled = ?, preferred_channel = ?, "
                + "version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND subject_type = ? AND subject_id = ? AND version = ?")) {
          upd.setInt(1, mEmail ? 1 : 0);
          upd.setInt(2, mSms ? 1 : 0);
          upd.setInt(3, tEmail ? 1 : 0);
          upd.setInt(4, tSms ? 1 : 0);
          upd.setString(5, prefChan);
          upd.setTimestamp(6, Timestamp.from(now));
          upd.setLong(7, tenantId);
          upd.setString(8, normType);
          upd.setLong(9, subjectId);
          upd.setInt(10, existingVer);
          if (upd.executeUpdate() != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        return new PreferenceView(tenantId, normType, subjectId, mEmail, mSms, tEmail, tSms, prefChan, existingVer + 1);
      }
    }
  }

  public Map<String, Object> processProviderCallback(
      String channel, String providerCode, String providerMessageId, String eventStatus) throws SQLException {
    Instant now = clock.instant();
    String normChannel = channel.trim().toUpperCase();
    String targetStatus = (eventStatus != null && (eventStatus.equalsIgnoreCase("BOUNCE")
        || eventStatus.equalsIgnoreCase("FAILED"))) ? "FAILED" : "DELIVERED";
    int updated = 0;
    try (Connection conn = dataSource.getConnection()) {
      if (providerMessageId != null && !providerMessageId.isBlank()) {
        // Terminal-state CAS guard: once DELIVERED, late FAILED/BOUNCE or duplicate receipts cannot regress it.
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE notification_delivery SET status = ?, delivered_at = ?, updated_at = ?, version = version + 1 "
                + "WHERE channel = ? AND provider_code = ? AND provider_message_id = ? "
                + "AND status <> 'DELIVERED'")) {
          upd.setString(1, targetStatus);
          upd.setTimestamp(2, "DELIVERED".equals(targetStatus) ? Timestamp.from(now) : null);
          upd.setTimestamp(3, Timestamp.from(now));
          upd.setString(4, normChannel);
          upd.setString(5, providerCode);
          upd.setString(6, providerMessageId.trim());
          updated = upd.executeUpdate();
        }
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
}
