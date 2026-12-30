package cc.ivera.alop.notification.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.notification.application.service.EmailDeliveryPort;
import cc.ivera.alop.notification.application.service.NotificationDispatchService;
import cc.ivera.alop.notification.application.service.NotificationManagementService;
import cc.ivera.alop.notification.application.service.SmsDeliveryPort;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "NOTIFICATION")
@RequestMapping("/api/admin/v1")
public class NotificationV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";
  private static final ErrorDefinition PROVIDER_NOT_CONFIGURED = new ErrorDefinition(
      "NOTIFICATION_PROVIDER_NOT_CONFIGURED", 501, false, "External notification provider is not configured");

  private final NotificationDispatchService service;
  private final NotificationManagementService managementService;
  private final ObjectProvider<SmsDeliveryPort> smsDeliveryPortProvider;
  private final ObjectProvider<EmailDeliveryPort> emailDeliveryPortProvider;

  public NotificationV1Controller(
      NotificationDispatchService service, NotificationManagementService managementService) {
    this(service, managementService, null, null);
  }

  @Autowired
  public NotificationV1Controller(
      NotificationDispatchService service,
      NotificationManagementService managementService,
      ObjectProvider<SmsDeliveryPort> smsDeliveryPortProvider,
      ObjectProvider<EmailDeliveryPort> emailDeliveryPortProvider) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.managementService = Objects.requireNonNull(managementService, "managementService must not be null");
    this.smsDeliveryPortProvider = smsDeliveryPortProvider;
    this.emailDeliveryPortProvider = emailDeliveryPortProvider;
  }

  public record DispatchSmsReq(String messageNo, String phone, String templateCode, Map<String, String> params) {}
  public record DispatchEmailReq(String messageNo, String toEmail, String subject, String htmlBody) {}

  public record EnqueueNotificationReq(
      String messageNo, String category, String businessType, long businessId,
      String ruleCode, String triggerKey, String recipientRefType, Long recipientRefId, String dedupKey) {
    public EnqueueNotificationReq(
        String messageNo, String category, String businessType, long businessId,
        String ruleCode, String triggerKey, String recipientRefType, String dedupKey) {
      this(messageNo, category, businessType, businessId, ruleCode, triggerKey, recipientRefType, null, dedupKey);
    }
  }

  public record NotificationRuleReq(
      String ruleCode, String businessEventType, String category, String recipientStrategy,
      List<String> channels, String fallbackPolicy, Integer priority, String quietHourPolicy) {}

  public record NotificationTemplateReq(
      String templateCode, String channel, String category, String subjectTemplate,
      String bodyTemplate, String plainTextTemplate, String providerTemplateRef) {}

  public record TemplatePreviewReq(String channel, Map<String, Object> variables) {}

  public record ProviderConfigReq(
      String channel, String providerMode, String providerCode, String senderIdentity,
      String credentialRef, String callbackSecretRef) {}

  public record PreferenceReq(
      Boolean marketingEmailEnabled, Boolean marketingSmsEnabled,
      Boolean transactionalEmailEnabled, Boolean transactionalSmsEnabled, String preferredChannel) {}

  public record EnqueueResponse(long messageId) {}
  public record RuleListResponse(List<NotificationManagementService.RuleView> items) {}
  public record ProviderConfigListResponse(List<NotificationManagementService.ProviderConfigView> items) {}
  public record DeliveryListResponse(List<NotificationManagementService.DeliveryView> items) {}

  @RequirePermission("notification:delivery:retry")
  @PostMapping("/notifications/enqueue")
  public ResponseEntity<ApiEnvelope<EnqueueResponse>> enqueue(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody EnqueueNotificationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new EnqueueResponse(service.enqueueIdempotent(
        actor.tenantId(), req.messageNo(), req.category(), req.businessType(), req.businessId(),
        req.ruleCode(), req.triggerKey(), req.recipientRefType(), req.recipientRefId(), req.dedupKey())));
  }

  @RequirePermission("notification:delivery:retry")
  @PostMapping("/notifications/dispatch-sms")
  public ResponseEntity<ApiEnvelope<SmsDeliveryPort.DeliveryOutcome>> dispatchSms(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody DispatchSmsReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      SmsDeliveryPort port = smsDeliveryPortProvider == null
          ? SmsDeliveryPort.unconfigured()
          : smsDeliveryPortProvider.getIfAvailable(SmsDeliveryPort::unconfigured);
      SmsDeliveryPort.DeliveryOutcome out = port.send(new SmsDeliveryPort.SmsSendRequest(
          req.messageNo(), req.phone(), req.templateCode(), req.params()));
      if ("UNCONFIGURED".equals(out.status())) {
        throw new BusinessException(PROVIDER_NOT_CONFIGURED);
      }
      return out;
    });
  }

  @RequirePermission("notification:delivery:retry")
  @PostMapping("/notifications/dispatch-email")
  public ResponseEntity<ApiEnvelope<SmsDeliveryPort.DeliveryOutcome>> dispatchEmail(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody DispatchEmailReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      EmailDeliveryPort port = emailDeliveryPortProvider == null
          ? EmailDeliveryPort.unconfigured()
          : emailDeliveryPortProvider.getIfAvailable(EmailDeliveryPort::unconfigured);
      SmsDeliveryPort.DeliveryOutcome out = port.send(new EmailDeliveryPort.EmailSendRequest(
          req.messageNo(), req.toEmail(), req.subject(), req.htmlBody()));
      if ("UNCONFIGURED".equals(out.status())) {
        throw new BusinessException(PROVIDER_NOT_CONFIGURED);
      }
      return out;
    });
  }

  @RequirePermission("notification:rule:view")
  @GetMapping("/notification-rules")
  public ResponseEntity<ApiEnvelope<RuleListResponse>> listRules(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new RuleListResponse(managementService.listRules(actor.tenantId())));
  }

  @RequirePermission("notification:rule:manage")
  @PostMapping("/notification-rules")
  public ResponseEntity<ApiEnvelope<NotificationManagementService.RuleView>> createRule(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody NotificationRuleReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> managementService.createRule(
        actor.tenantId(), req.ruleCode(), req.businessEventType(), req.category(),
        req.recipientStrategy(), req.channels(), req.fallbackPolicy(),
        req.priority(), req.quietHourPolicy()));
  }

  @RequirePermission("notification:template:manage")
  @PostMapping("/notification-templates")
  public ResponseEntity<ApiEnvelope<NotificationManagementService.TemplateView>> createTemplate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody NotificationTemplateReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> managementService.createTemplate(
        actor.tenantId(), req.templateCode(), req.channel(), req.category(),
        req.subjectTemplate(), req.bodyTemplate(), req.plainTextTemplate(), req.providerTemplateRef()));
  }

  @RequirePermission("notification:template:view")
  @PostMapping("/notification-templates/{templateCode}/preview")
  public ResponseEntity<ApiEnvelope<Object>> previewTemplate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("templateCode") String templateCode,
      @RequestBody TemplatePreviewReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> managementService.previewTemplate(
        actor.tenantId(), templateCode, req.channel(), req.variables()));
  }

  @RequirePermission("notification:provider:manage")
  @GetMapping("/notification-provider-configs")
  public ResponseEntity<ApiEnvelope<ProviderConfigListResponse>> listProviderConfigs(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ProviderConfigListResponse(managementService.listProviderConfigs(actor.tenantId())));
  }

  @RequirePermission("notification:provider:manage")
  @PostMapping("/notification-provider-configs")
  public ResponseEntity<ApiEnvelope<NotificationManagementService.ProviderConfigView>> createProviderConfig(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ProviderConfigReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> managementService.createProviderConfig(
        actor.tenantId(), req.channel(), req.providerMode(), req.providerCode(),
        req.senderIdentity(), req.credentialRef(), req.callbackSecretRef()));
  }

  @RequirePermission("notification:delivery:view")
  @GetMapping("/notification-deliveries")
  public ResponseEntity<ApiEnvelope<DeliveryListResponse>> listDeliveries(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "channel", required = false) String channel,
      @RequestParam(value = "businessType", required = false) String businessType,
      @RequestParam(value = "businessId", required = false) Long businessId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new DeliveryListResponse(managementService.listDeliveries(
        actor.tenantId(), status, channel, businessType, businessId)));
  }

  @RequirePermission("notification:delivery:retry")
  @PostMapping("/notification-deliveries/{deliveryId}/retry")
  public ResponseEntity<ApiEnvelope<NotificationManagementService.DeliveryView>> retryDelivery(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("deliveryId") long deliveryId,
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> managementService.retryDelivery(actor.tenantId(), deliveryId, idempotencyKey));
  }

  @RequirePermission("notification:rule:view")
  @GetMapping("/notification-preferences/{subjectType}/{subjectId}")
  public ResponseEntity<ApiEnvelope<NotificationManagementService.PreferenceView>> getPreference(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("subjectType") String subjectType,
      @PathVariable("subjectId") long subjectId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> managementService.getPreference(actor.tenantId(), subjectType, subjectId));
  }

  @RequirePermission("notification:rule:manage")
  @PutMapping("/notification-preferences/{subjectType}/{subjectId}")
  public ResponseEntity<ApiEnvelope<NotificationManagementService.PreferenceView>> upsertPreference(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("subjectType") String subjectType,
      @PathVariable("subjectId") long subjectId,
      @RequestBody PreferenceReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> managementService.upsertPreference(
        actor.tenantId(), subjectType, subjectId,
        req.marketingEmailEnabled(), req.marketingSmsEnabled(),
        req.transactionalEmailEnabled(), req.transactionalSmsEnabled(), req.preferredChannel()));
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, SqlAction<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("NOTIFICATION_UNAVAILABLE", "Notification dependency unavailable", tid));
    }
  }
}
