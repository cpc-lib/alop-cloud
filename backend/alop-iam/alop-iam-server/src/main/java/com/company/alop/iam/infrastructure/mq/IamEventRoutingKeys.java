package com.company.alop.iam.infrastructure.mq;

/** RabbitMQ exchange and routing key constants for IAM domain events. */
public final class IamEventRoutingKeys {
  public static final String EXCHANGE = "alop.events";
  public static final String MEMBERSHIP_DISABLED = "iam.membership.disabled.v1";
  public static final String PERMISSION_CHANGED = "iam.permission.changed.v1";
  public static final String SUPPORT_SESSION_AUDITED = "iam.support-session.audited.v1";
  public static final String TENANT_PROVISIONING_COMPLETED = "iam.tenant.provisioning.completed.v1";
  public static final String TENANT_PROVISIONING_FAILED = "iam.tenant.provisioning.failed.v1";

  private IamEventRoutingKeys() {
  }
}
