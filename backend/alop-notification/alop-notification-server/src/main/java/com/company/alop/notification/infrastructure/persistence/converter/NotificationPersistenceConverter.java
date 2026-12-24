package com.company.alop.notification.infrastructure.persistence.converter;

import com.company.alop.notification.api.enums.FallbackPolicy;
import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.api.enums.RecipientStrategy;
import com.company.alop.notification.domain.delivery.NotificationDelivery;
import com.company.alop.notification.domain.model.NotificationProviderConfig;
import com.company.alop.notification.domain.model.NotificationRule;
import com.company.alop.notification.domain.preference.RecipientPreference;
import com.company.alop.notification.domain.template.NotificationTemplate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Bidirectional converter between MyBatis persistence rows and pure domain aggregates.
 */
public final class NotificationPersistenceConverter {

  private NotificationPersistenceConverter() {}

  public static NotificationRule toRule(Map<String, Object> row) {
    return new NotificationRule(
        toLong(col(row, "id")),
        toLong(col(row, "tenant_id")),
        toStr(col(row, "rule_code")),
        toStr(col(row, "business_event_type")),
        NotificationCategory.valueOf(toStr(col(row, "category")).toUpperCase(Locale.ROOT)),
        RecipientStrategy.valueOf(toStr(col(row, "recipient_strategy")).toUpperCase(Locale.ROOT)),
        parseChannels(toStr(col(row, "channel_json"))),
        Map.of(),
        FallbackPolicy.valueOf(defaultIfBlank(toStr(col(row, "fallback_policy")), "NONE").toUpperCase(Locale.ROOT)),
        defaultIfBlank(toStr(col(row, "quiet_hour_policy")), "DEFAULT"),
        toInt(col(row, "priority")),
        defaultIfBlank(toStr(col(row, "status")), "ACTIVE"),
        toInt(col(row, "version")));
  }

  public static String toChannelJson(List<NotificationChannel> channels) {
    return "[" + channels.stream()
        .map(c -> "\"" + c.name() + "\"")
        .collect(Collectors.joining(",")) + "]";
  }

  public static NotificationTemplate toTemplate(
      long tenantId, String templateCode, NotificationChannel channel, Map<String, Object> row) {
    String subject = toStr(col(row, "subject_template"));
    String body = toStr(col(row, "body_template"));
    int versionNo = toInt(col(row, "version_no"));
    String catRaw = toStr(col(row, "category"));
    NotificationCategory category = (catRaw == null || catRaw.isBlank())
        ? NotificationCategory.TRANSACTIONAL
        : NotificationCategory.valueOf(catRaw.toUpperCase(Locale.ROOT));
    long id = col(row, "id") == null ? 0L : toLong(col(row, "id"));
    return new NotificationTemplate(
        id,
        tenantId,
        templateCode,
        channel,
        category,
        versionNo,
        subject,
        body,
        toStr(col(row, "plain_text_template")),
        toStr(col(row, "provider_template_ref")),
        defaultIfBlank(toStr(col(row, "status")), "ACTIVE"));
  }

  public static NotificationProviderConfig toProviderConfig(Map<String, Object> row) {
    return new NotificationProviderConfig(
        toLong(col(row, "id")),
        toLong(col(row, "tenant_id")),
        NotificationChannel.valueOf(toStr(col(row, "channel")).toUpperCase(Locale.ROOT)),
        NotificationProviderConfig.ProviderMode.valueOf(
            toStr(col(row, "provider_mode")).toUpperCase(Locale.ROOT)),
        toStr(col(row, "provider_code")),
        toStr(col(row, "sender_identity")),
        toStr(col(row, "credential_ref")),
        toStr(col(row, "callback_secret_ref")),
        defaultIfBlank(toStr(col(row, "status")), "ACTIVE"),
        toInt(col(row, "version")));
  }

  public static RecipientPreference toPreference(
      long tenantId, String subjectType, long subjectId, Map<String, Object> row) {
    if (row == null) {
      return RecipientPreference.defaults(tenantId, subjectType, subjectId);
    }
    String prefChanRaw = defaultIfBlank(toStr(col(row, "preferred_channel")), "EMAIL");
    return new RecipientPreference(
        tenantId,
        subjectType,
        subjectId,
        toInt(col(row, "marketing_email_enabled")) == 1,
        toInt(col(row, "marketing_sms_enabled")) == 1,
        toInt(col(row, "transactional_email_enabled")) == 1,
        toInt(col(row, "transactional_sms_enabled")) == 1,
        NotificationChannel.valueOf(prefChanRaw.toUpperCase(Locale.ROOT)),
        toInt(col(row, "version")));
  }

  public static NotificationDelivery toDelivery(Map<String, Object> row) {
    return NotificationDelivery.pending(
        toLong(col(row, "tenant_id")),
        toLong(col(row, "id")),
        toStr(col(row, "channel")));
  }

  public static List<NotificationChannel> parseChannels(String channelJson) {
    if (channelJson == null || channelJson.isBlank()) {
      return List.of();
    }
    String stripped = channelJson.trim();
    if (stripped.startsWith("[") && stripped.endsWith("]")) {
      stripped = stripped.substring(1, stripped.length() - 1);
    }
    List<NotificationChannel> result = new ArrayList<>();
    for (String part : stripped.split(",")) {
      String token = part.replace("\"", "").replace("'", "").trim();
      if (!token.isEmpty()) {
        result.add(NotificationChannel.valueOf(token.toUpperCase(Locale.ROOT)));
      }
    }
    return result;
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
    if (val == null) return 0;
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static String defaultIfBlank(String val, String fallback) {
    return (val == null || val.isBlank()) ? fallback : val.trim();
  }
}
