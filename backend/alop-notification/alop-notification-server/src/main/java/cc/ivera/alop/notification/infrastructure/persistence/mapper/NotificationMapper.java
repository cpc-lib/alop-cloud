package cc.ivera.alop.notification.infrastructure.persistence.mapper;

import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationDeliveryAttemptRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationDeliveryRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationMessageRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationPreferenceRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationProviderConfigRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationRuleRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationTemplateRowEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface NotificationMapper {

  Long findMessageIdByDedupKey(
      @Param("tenantId") long tenantId,
      @Param("dedupKey") String dedupKey);

  int insertMessageMinimal(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("messageNo") String messageNo,
      @Param("category") String category,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId,
      @Param("ruleCode") String ruleCode,
      @Param("triggerKey") String triggerKey,
      @Param("recipientRefType") String recipientRefType,
      @Param("dedupKey") String dedupKey,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertMessageFull(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("messageNo") String messageNo,
      @Param("category") String category,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId,
      @Param("businessEventId") String businessEventId,
      @Param("ruleCode") String ruleCode,
      @Param("triggerKey") String triggerKey,
      @Param("recipientRefType") String recipientRefType,
      @Param("recipientRefId") Long recipientRefId,
      @Param("dedupKey") String dedupKey,
      @Param("traceId") String traceId,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  List<NotificationRuleRowEntity> listRules(@Param("tenantId") long tenantId);

  int insertRule(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("ruleCode") String ruleCode,
      @Param("businessEventType") String businessEventType,
      @Param("category") String category,
      @Param("recipientStrategy") String recipientStrategy,
      @Param("channelJson") String channelJson,
      @Param("fallbackPolicy") String fallbackPolicy,
      @Param("quietHourPolicy") String quietHourPolicy,
      @Param("priority") int priority,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int nextTemplateVersion(
      @Param("tenantId") long tenantId,
      @Param("templateCode") String templateCode,
      @Param("channel") String channel);

  int insertTemplate(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("templateCode") String templateCode,
      @Param("channel") String channel,
      @Param("category") String category,
      @Param("versionNo") int versionNo,
      @Param("subjectTemplate") String subjectTemplate,
      @Param("bodyTemplate") String bodyTemplate,
      @Param("plainTextTemplate") String plainTextTemplate,
      @Param("providerTemplateRef") String providerTemplateRef,
      @Param("createdAt") LocalDateTime createdAt);

  NotificationTemplateRowEntity findLatestActiveTemplate(
      @Param("tenantId") long tenantId,
      @Param("templateCode") String templateCode,
      @Param("channel") String channel);

  List<NotificationProviderConfigRowEntity> listProviderConfigs(@Param("tenantId") long tenantId);

  Long findActiveProviderTenantId(
      @Param("channel") String channel,
      @Param("providerCode") String providerCode);

  int insertProviderConfig(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("providerMode") String providerMode,
      @Param("providerCode") String providerCode,
      @Param("senderIdentity") String senderIdentity,
      @Param("credentialRef") String credentialRef,
      @Param("callbackSecretRef") String callbackSecretRef,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  List<NotificationDeliveryRowEntity> listDeliveries(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("channel") String channel,
      @Param("businessType") String businessType,
      @Param("businessId") Long businessId);

  NotificationDeliveryRowEntity findDeliveryForRetry(
      @Param("tenantId") long tenantId,
      @Param("deliveryId") long deliveryId);

  int markDeliveryRetryQueued(
      @Param("tenantId") long tenantId,
      @Param("deliveryId") long deliveryId,
      @Param("version") int version,
      @Param("nextRetryAt") LocalDateTime nextRetryAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertDeliveryAttempt(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("deliveryId") long deliveryId,
      @Param("attemptNo") int attemptNo,
      @Param("providerRequestNo") String providerRequestNo,
      @Param("attemptedAt") LocalDateTime attemptedAt);

  NotificationDeliveryAttemptRowEntity findDeliveryAttemptByRequestNo(
      @Param("tenantId") long tenantId,
      @Param("providerRequestNo") String providerRequestNo);

  NotificationPreferenceRowEntity findPreference(
      @Param("tenantId") long tenantId,
      @Param("subjectType") String subjectType,
      @Param("subjectId") long subjectId);

  Integer findPreferenceVersion(
      @Param("tenantId") long tenantId,
      @Param("subjectType") String subjectType,
      @Param("subjectId") long subjectId);

  int insertPreference(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("subjectType") String subjectType,
      @Param("subjectId") long subjectId,
      @Param("marketingEmailEnabled") int marketingEmailEnabled,
      @Param("marketingSmsEnabled") int marketingSmsEnabled,
      @Param("transactionalEmailEnabled") int transactionalEmailEnabled,
      @Param("transactionalSmsEnabled") int transactionalSmsEnabled,
      @Param("preferredChannel") String preferredChannel,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updatePreference(
      @Param("tenantId") long tenantId,
      @Param("subjectType") String subjectType,
      @Param("subjectId") long subjectId,
      @Param("version") int version,
      @Param("marketingEmailEnabled") int marketingEmailEnabled,
      @Param("marketingSmsEnabled") int marketingSmsEnabled,
      @Param("transactionalEmailEnabled") int transactionalEmailEnabled,
      @Param("transactionalSmsEnabled") int transactionalSmsEnabled,
      @Param("preferredChannel") String preferredChannel,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateDeliveryFromCallback(
      @Param("targetStatus") String targetStatus,
      @Param("deliveredAt") LocalDateTime deliveredAt,
      @Param("updatedAt") LocalDateTime updatedAt,
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("providerCode") String providerCode,
      @Param("providerMessageId") String providerMessageId);

  List<NotificationMessageRowEntity> listMyMessages(
      @Param("tenantId") long tenantId,
      @Param("recipientRefId") long recipientRefId,
      @Param("unreadOnly") Boolean unreadOnly);

  int markMessageRead(
      @Param("tenantId") long tenantId,
      @Param("notificationId") long notificationId,
      @Param("recipientRefId") long recipientRefId,
      @Param("completedAt") LocalDateTime completedAt,
      @Param("updatedAt") LocalDateTime updatedAt);
}
