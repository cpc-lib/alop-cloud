package com.company.alop.tenant.infrastructure.persistence.entity;

import java.sql.Timestamp;

/** Row entity for the frozen {@code alop_tenant.support_session} table. */
public class SupportSessionEntity {

  private Long id;
  private Long platformUserId;
  private Long tenantId;
  private String reason;
  private String permissionsJson;
  private Timestamp startTime;
  private Timestamp expireTime;
  private String status;
  private Timestamp createdAt;

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public Long getPlatformUserId() {
    return platformUserId;
  }

  public void setPlatformUserId(Long platformUserId) {
    this.platformUserId = platformUserId;
  }

  public Long getTenantId() {
    return tenantId;
  }

  public void setTenantId(Long tenantId) {
    this.tenantId = tenantId;
  }

  public String getReason() {
    return reason;
  }

  public void setReason(String reason) {
    this.reason = reason;
  }

  public String getPermissionsJson() {
    return permissionsJson;
  }

  public void setPermissionsJson(String permissionsJson) {
    this.permissionsJson = permissionsJson;
  }

  public Timestamp getStartTime() {
    return startTime;
  }

  public void setStartTime(Timestamp startTime) {
    this.startTime = startTime;
  }

  public Timestamp getExpireTime() {
    return expireTime;
  }

  public void setExpireTime(Timestamp expireTime) {
    this.expireTime = expireTime;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public Timestamp getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Timestamp createdAt) {
    this.createdAt = createdAt;
  }
}
